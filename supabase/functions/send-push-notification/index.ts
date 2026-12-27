// send-push-notification — kirim push FCM saat pesan baru masuk.
//
// Dipanggil oleh Database Webhook Supabase pada INSERT tabel public.messages
// (payload: { type: "INSERT", table: "messages", record: {...}, ... }).
// Fungsi ini mengambil token FCM penerima dari public.device_tokens lalu
// mengirim pesan data-only prioritas tinggi ke FCM HTTP v1; APK yang
// menampilkan notifikasinya (nama pengirim, cuplikan, ketuk -> ruang chat).
//
// Secret yang dibutuhkan (Supabase > Edge Functions > Secrets):
//   FIREBASE_SERVICE_ACCOUNT  isi JSON service account Firebase (utuh)
//   WEBHOOK_SECRET            (opsional tapi disarankan) nilai acak yang
//                             sama dengan header x-webhook-secret di webhook
// SUPABASE_URL dan SUPABASE_SERVICE_ROLE_KEY disediakan otomatis oleh
// runtime Edge Functions. JANGAN commit service account ke repo.

interface MessageRecord {
  id?: string;
  sender_id?: string;
  receiver_id?: string;
  type?: string;
  content?: string | null;
  image_url?: string | null;
}

interface ServiceAccount {
  project_id: string;
  client_email: string;
  private_key: string;
}

function previewOf(record: MessageRecord): string {
  const content = (record.content ?? "").trim();
  if (record.type === "buzz" || content === "⚡ BUZZ!") return "⚡ Buzz!";
  if (record.type === "image") return "📷 Foto";
  if (record.type === "sticker") return "🧸 Stiker";
  if (record.type === "video") return "🎬 Video";
  if (record.type === "file") return "📎 Berkas";
  if (content) return content.length > 140 ? content.slice(0, 140) + "…" : content;
  if (record.image_url) return "📷 Foto";
  return "Pesan baru";
}

function base64UrlEncode(data: Uint8Array | string): string {
  const bytes = typeof data === "string" ? new TextEncoder().encode(data) : data;
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

/** Tukar service account Firebase menjadi OAuth2 access token (scope FCM). */
async function getAccessToken(sa: ServiceAccount): Promise<string> {
  const now = Math.floor(Date.now() / 1000);
  const header = base64UrlEncode(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const claims = base64UrlEncode(JSON.stringify({
    iss: sa.client_email,
    scope: "https://www.googleapis.com/auth/firebase.messaging",
    aud: "https://oauth2.googleapis.com/token",
    iat: now,
    exp: now + 3600,
  }));
  const unsigned = `${header}.${claims}`;

  const pemBody = sa.private_key
    .replace("-----BEGIN PRIVATE KEY-----", "")
    .replace("-----END PRIVATE KEY-----", "")
    .replace(/\s+/g, "");
  const der = Uint8Array.from(atob(pemBody), (c) => c.charCodeAt(0));
  const key = await crypto.subtle.importKey(
    "pkcs8",
    der.buffer as ArrayBuffer,
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"],
  );
  const signature = await crypto.subtle.sign(
    "RSASSA-PKCS1-v1_5",
    key,
    new TextEncoder().encode(unsigned),
  );
  const jwt = `${unsigned}.${base64UrlEncode(new Uint8Array(signature))}`;

  const response = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion: jwt,
    }),
  });
  if (!response.ok) {
    throw new Error(`OAuth2 gagal (${response.status}): ${await response.text()}`);
  }
  const json = await response.json();
  return json.access_token as string;
}

Deno.serve(async (request) => {
  if (request.method !== "POST") {
    return Response.json({ error: "Method not allowed" }, { status: 405 });
  }

  // Webhook secret (bila diset): hanya Database Webhook kita yang boleh
  // memicu push. Header diatur di dashboard saat membuat webhook.
  const webhookSecret = Deno.env.get("WEBHOOK_SECRET");
  if (webhookSecret && request.headers.get("x-webhook-secret") !== webhookSecret) {
    return Response.json({ error: "Unauthorized" }, { status: 401 });
  }

  try {
    const payload = await request.json();
    const record: MessageRecord = payload.record ?? payload;
    const senderId = record.sender_id;
    const receiverId = record.receiver_id;
    if (!senderId || !receiverId || senderId === receiverId) {
      return Response.json({ skipped: "record tidak lengkap / pesan ke diri sendiri" });
    }
    if (payload.type && payload.type !== "INSERT") {
      return Response.json({ skipped: `event ${payload.type}` });
    }

    const supabaseUrl = Deno.env.get("SUPABASE_URL")!;
    const serviceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
    const restHeaders = {
      apikey: serviceRoleKey,
      Authorization: `Bearer ${serviceRoleKey}`,
      "Content-Type": "application/json",
    };

    // Nama pengirim untuk judul notifikasi.
    let senderName = "Private Chat";
    const profileRes = await fetch(
      `${supabaseUrl}/rest/v1/profiles?select=name&id=eq.${senderId}&limit=1`,
      { headers: restHeaders },
    );
    if (profileRes.ok) {
      const rows = await profileRes.json();
      if (rows[0]?.name) senderName = rows[0].name;
    }

    // Semua perangkat penerima yang terdaftar.
    const tokensRes = await fetch(
      `${supabaseUrl}/rest/v1/device_tokens?select=token&user_id=eq.${receiverId}`,
      { headers: restHeaders },
    );
    if (!tokensRes.ok) {
      throw new Error(`Ambil device_tokens gagal (${tokensRes.status}): ${await tokensRes.text()}`);
    }
    const tokenRows: { token: string }[] = await tokensRes.json();
    if (tokenRows.length === 0) {
      return Response.json({ sent: 0, reason: "penerima belum punya token FCM" });
    }

    const saJson = Deno.env.get("FIREBASE_SERVICE_ACCOUNT");
    if (!saJson) throw new Error("Secret FIREBASE_SERVICE_ACCOUNT belum diset.");
    const serviceAccount = JSON.parse(saJson) as ServiceAccount;
    const accessToken = await getAccessToken(serviceAccount);

    const preview = previewOf(record);
    let sent = 0;
    const deadTokens: string[] = [];
    for (const { token } of tokenRows) {
      const fcmRes = await fetch(
        `https://fcm.googleapis.com/v1/projects/${serviceAccount.project_id}/messages:send`,
        {
          method: "POST",
          headers: {
            Authorization: `Bearer ${accessToken}`,
            "Content-Type": "application/json",
          },
          body: JSON.stringify({
            message: {
              token,
              // Data-only: APK yang membangun notifikasi (grouping,
              // ketuk -> ruang chat), di foreground maupun background.
              data: {
                sender_id: senderId,
                sender_name: senderName,
                preview,
                message_id: record.id ?? "",
                type: record.type ?? "text",
              },
              android: {
                priority: "HIGH",
                ttl: "86400s",
                collapse_key: `chat_${senderId}`,
              },
            },
          }),
        },
      );
      if (fcmRes.ok) {
        sent++;
      } else {
        const errorBody = await fcmRes.text();
        // Token mati (app di-uninstall / token dirotasi): bersihkan.
        if (
          fcmRes.status === 404 ||
          errorBody.includes("UNREGISTERED") ||
          errorBody.includes("INVALID_ARGUMENT")
        ) {
          deadTokens.push(token);
        } else {
          console.error(`FCM gagal (${fcmRes.status}): ${errorBody}`);
        }
      }
    }

    for (const token of deadTokens) {
      await fetch(
        `${supabaseUrl}/rest/v1/device_tokens?token=eq.${encodeURIComponent(token)}`,
        { method: "DELETE", headers: restHeaders },
      );
    }

    return Response.json({ sent, deadTokensRemoved: deadTokens.length });
  } catch (error) {
    console.error(error);
    return Response.json(
      { error: error instanceof Error ? error.message : String(error) },
      { status: 500 },
    );
  }
});
