# Push notifikasi FCM — panduan pasang

Notifikasi APK Kotlin Private Chat memakai **FCM (Firebase Cloud
Messaging)** sungguhan: notifikasi hanya muncul saat pesan masuk, tanpa
layanan latar / notifikasi persisten. Tiga bagian: APK (token), Supabase
(tabel + Edge Function pengirim), Firebase (proyek milik Mas Dien).

Kode APK + Edge Function + SQL sudah disiapkan di repo. Yang tersisa
adalah langkah yang butuh akun Mas Dien sendiri — **jangan kirim
password/token/service account lewat chat**.

## 1. Firebase (Mas Dien)

1. Buka https://console.firebase.google.com → **Add project**
   (nama bebas, mis. `private-chat`; Google Analytics boleh dimatikan).
2. Di proyek itu: **Add app → Android**, package name persis
   `com.masdien.privatechat`. Unduh **`google-services.json`** lalu kirim
   file itu ke Dhy (file ini bukan rahasia; memang ikut di dalam APK).
   Dhy menaruhnya di `android-kotlin/app/google-services.json`, push,
   dan CI menerbitkan APK FCM ke Release `apk-kotlin`.
3. Untuk server pengirim: **Project settings → Service accounts →
   Generate new private key**. File JSON hasilnya adalah kredensial
   rahasia — **jangan kirim ke chat / jangan commit**. File itu hanya
   ditempel sebagai secret Supabase di langkah 2c.

## 2. Supabase (Mas Dien, di dashboard proyek Private Chat)

a. **SQL Editor** → tempel isi
   `supabase/migrations/20261227_device_tokens.sql` → **Run**.
   (Membuat tabel `device_tokens` + RLS; aman dijalankan ulang.)

b. **Edge Functions → Deploy a new function** → nama persis
   `send-push-notification`, tempel isi `index.ts` di folder ini →
   **Deploy**. (Atau via CLI: `supabase functions deploy
   send-push-notification`.) Matikan **Verify JWT** untuk fungsi ini
   (webhook database tidak membawa JWT pengguna; keamanan dijaga
   `WEBHOOK_SECRET` di bawah).

c. **Edge Functions → Secrets** → tambah:
   - `FIREBASE_SERVICE_ACCOUNT` = isi utuh file JSON service account
     dari langkah 1.3.
   - `WEBHOOK_SECRET` = teks acak panjang buatan sendiri
     (mis. hasil password generator).

d. **Database → Webhooks → Create a new hook**:
   - Table: `public.messages`, Events: **Insert** saja.
   - Type: **Supabase Edge Functions** → `send-push-notification`.
   - HTTP Headers: tambah `x-webhook-secret` = nilai yang sama dengan
     secret `WEBHOOK_SECRET` di langkah 2c.
   - Simpan.

## 3. Uji

1. Install APK baru dari Release `apk-kotlin` (menimpa versi lama),
   buka, login, izinkan notifikasi. Token HP otomatis tersimpan ke
   tabel `device_tokens` (cek di Table Editor: ada baris user kamu).
2. Tutup aplikasi (boleh swipe dari recent apps — push tetap datang).
3. Minta pasangan kirim pesan dari web → notifikasi muncul dengan nama
   pengirim + cuplikan, bunyi/getar; ketuk → langsung ruang chatnya.
4. Kalau tidak muncul: cek **Edge Functions → send-push-notification →
   Logs** (balasan `{"sent":1}` berarti FCM menerima), lalu pengaturan
   notifikasi Private Chat di HP (izin + channel "Pesan masuk").

Catatan: di Xiaomi/Redmi (MIUI/HyperOS) push FCM tidak butuh Autostart /
baterai "Tidak dibatasi" seperti layanan latar lama; cukup izin
notifikasi aplikasi menyala.
