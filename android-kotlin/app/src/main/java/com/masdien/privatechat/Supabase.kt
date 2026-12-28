package com.masdien.privatechat

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Klien Supabase untuk Private Chat — database yang sama persis dengan web
 * (https://sansandyy162-stack.github.io/public-chat/).
 *
 * Sengaja memakai REST (PostgREST + Auth) dan WebSocket Realtime (protokol
 * Phoenix) langsung lewat OkHttp, tanpa SDK tambahan, supaya build CI stabil.
 * Kunci di bawah adalah publishable/anon key yang sama dengan yang terbit
 * publik di app.js web — aman di APK, akses data tetap dijaga RLS + JWT user.
 */
object SupabaseConfig {
    const val URL = "https://wsbwhnkarhwqwlgrtxgp.supabase.co"
    const val ANON_KEY = "sb_publishable_hbKTQ8whgf8Lc6wMDxYr_Q_gBGGKvEe"
}

data class Profile(
    val id: String,
    val name: String,
    val avatarUrl: String?,
    val lastSeen: String?,
    var unreadCount: Int = 0,
    var lastMessage: String = "",
    var lastMessageAt: String = ""
)

data class Message(
    val id: String?,
    val clientId: String?,
    val senderId: String,
    val receiverId: String,
    val type: String,
    val content: String,
    val imageUrl: String?,
    val replyTo: String?,
    val createdAt: String,
    val editedAt: String?,
    val readAt: String?,
    val pending: Boolean = false,
    val failed: Boolean = false
)

class ApiException(message: String) : Exception(message)

/**
 * org.json optString() mengembalikan string "null" untuk nilai JSON null
 * (bukan string kosong), sehingga kolom SQL NULL seperti edited_at/read_at
 * terbaca sebagai teks "null" yang non-null. Helper ini mengembalikan
 * null sungguhan untuk nilai JSON null / kosong.
 */
private fun JSONObject.optStringOrNull(name: String): String? =
    if (isNull(name)) null else optString(name).ifBlank { null }


class SupabaseApi(context: Context) {

    private val prefs = context.getSharedPreferences("private_chat_session", Context.MODE_PRIVATE)

    private val http = OkHttpClient.Builder()
        .callTimeout(25, TimeUnit.SECONDS)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    var accessToken: String?
        get() = prefs.getString("access_token", null)
        private set(value) = prefs.edit().putString("access_token", value).apply()

    private var refreshToken: String?
        get() = prefs.getString("refresh_token", null)
        set(value) = prefs.edit().putString("refresh_token", value).apply()

    private var expiresAtEpochSec: Long
        get() = prefs.getLong("expires_at", 0L)
        set(value) = prefs.edit().putLong("expires_at", value).apply()

    var userId: String?
        get() = prefs.getString("user_id", null)
        private set(value) = prefs.edit().putString("user_id", value).apply()

    var userEmail: String?
        get() = prefs.getString("user_email", null)
        private set(value) = prefs.edit().putString("user_email", value).apply()

    val isLoggedIn: Boolean get() = accessToken != null && userId != null

    // ---------------------------------------------------------------
    // HTTP dasar
    // ---------------------------------------------------------------

    private fun requestBuilder(path: String, authenticated: Boolean = true): Request.Builder {
        val builder = Request.Builder()
            .url(SupabaseConfig.URL + path)
            .header("apikey", SupabaseConfig.ANON_KEY)
            .header("Content-Type", "application/json")
        val token = if (authenticated) accessToken else null
        builder.header("Authorization", "Bearer " + (token ?: SupabaseConfig.ANON_KEY))
        return builder
    }

    private fun execute(request: Request): Pair<Int, String> {
        http.newCall(request).execute().use { response: Response ->
            return response.code to (response.body?.string() ?: "")
        }
    }

    private fun errorMessage(body: String, fallback: String): String {
        return try {
            val json = JSONObject(body)
            json.optString("msg")
                .ifBlank { json.optString("message") }
                .ifBlank { json.optString("error_description") }
                .ifBlank { json.optString("error") }
                .ifBlank { fallback }
        } catch (e: Exception) {
            fallback
        }
    }

    private suspend fun ensureFreshToken() {
        val refresh = refreshToken ?: return
        val nowSec = System.currentTimeMillis() / 1000
        if (accessToken != null && expiresAtEpochSec - nowSec > 60) return
        withContext(Dispatchers.IO) {
            val payload = JSONObject().put("refresh_token", refresh)
            val request = requestBuilder("/auth/v1/token?grant_type=refresh_token", authenticated = false)
                .post(payload.toString().toRequestBody(JSON_MEDIA))
                .build()
            val (code, body) = execute(request)
            if (code in 200..299) {
                saveSession(JSONObject(body))
            }
        }
    }

    private fun saveSession(json: JSONObject) {
        accessToken = json.optString("access_token").ifBlank { null }
        refreshToken = json.optString("refresh_token").ifBlank { null }
        val expiresIn = json.optLong("expires_in", 3600)
        expiresAtEpochSec = System.currentTimeMillis() / 1000 + expiresIn
        val user = json.optJSONObject("user")
        if (user != null) {
            userId = user.optString("id").ifBlank { null }
            userEmail = user.optString("email").ifBlank { null }
        }
    }

    fun clearSession() {
        prefs.edit().clear().apply()
    }

    // ---------------------------------------------------------------
    // Auth — alur sama dengan web: email + password
    // ---------------------------------------------------------------

    suspend fun login(email: String, password: String) = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("email", email.trim().lowercase())
            .put("password", password)
        val request = requestBuilder("/auth/v1/token?grant_type=password", authenticated = false)
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()
        val (code, body) = execute(request)
        if (code !in 200..299) {
            throw ApiException(errorMessage(body, "Login gagal. Periksa email dan password."))
        }
        saveSession(JSONObject(body))
        if (!isLoggedIn) throw ApiException("Login gagal: sesi tidak diterima.")
    }

    /** Mengembalikan true bila langsung dapat sesi (auto-login), false bila harus login manual. */
    suspend fun register(name: String, email: String, password: String): Boolean =
        withContext(Dispatchers.IO) {
            val payload = JSONObject()
                .put("email", email.trim().lowercase())
                .put("password", password)
                .put("data", JSONObject().put("name", name.trim()))
            val request = requestBuilder("/auth/v1/signup", authenticated = false)
                .post(payload.toString().toRequestBody(JSON_MEDIA))
                .build()
            val (code, body) = execute(request)
            if (code !in 200..299) {
                throw ApiException(errorMessage(body, "Pendaftaran gagal."))
            }
            val json = JSONObject(body)
            if (json.optString("access_token").isNotBlank()) {
                saveSession(json)
                true
            } else {
                false
            }
        }

    suspend fun logout() {
        try {
            ensureFreshToken()
            withContext(Dispatchers.IO) {
                val request = requestBuilder("/auth/v1/logout")
                    .post("{}".toRequestBody(JSON_MEDIA))
                    .build()
                execute(request)
            }
        } catch (e: Exception) {
            // Tetap keluar secara lokal walau server tidak terjangkau.
        }
        clearSession()
    }

    // ---------------------------------------------------------------
    // REST helper
    // ---------------------------------------------------------------

    private suspend fun restGet(path: String): JSONArray {
        ensureFreshToken()
        return withContext(Dispatchers.IO) {
            val request = requestBuilder(path).get().build()
            val (code, body) = execute(request)
            if (code !in 200..299) {
                throw ApiException(errorMessage(body, "Gagal memuat data ($code)."))
            }
            if (body.isBlank()) {
                JSONArray()
            } else {
                try {
                    JSONArray(body)
                } catch (e: Exception) {
                    throw ApiException("Balasan server tidak terbaca. Coba lagi.")
                }
            }
        }
    }

    private suspend fun restSend(method: String, path: String, payload: JSONObject?, prefer: String?): String {
        ensureFreshToken()
        return withContext(Dispatchers.IO) {
            val builder = requestBuilder(path)
            if (prefer != null) builder.header("Prefer", prefer)
            val body = (payload?.toString() ?: "{}").toRequestBody(JSON_MEDIA)
            when (method) {
                "POST" -> builder.post(body)
                "PATCH" -> builder.patch(body)
                else -> builder.method(method, body)
            }
            val (code, responseBody) = execute(builder.build())
            if (code !in 200..299) {
                throw ApiException(errorMessage(responseBody, "Permintaan gagal ($code)."))
            }
            responseBody
        }
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    // ---------------------------------------------------------------
    // Profiles
    // ---------------------------------------------------------------

    private fun parseProfile(json: JSONObject): Profile = Profile(
        id = json.optString("id"),
        name = json.optString("name").ifBlank { "Tanpa nama" },
        avatarUrl = json.optStringOrNull("avatar_url"),
        lastSeen = json.optStringOrNull("last_seen")
    )

    suspend fun myProfile(): Profile? {
        val me = userId ?: return null
        val rows = restGet("/rest/v1/profiles?select=*&id=eq.${enc(me)}&limit=1")
        return if (rows.length() > 0) parseProfile(rows.getJSONObject(0)) else null
    }

    suspend fun profileById(id: String): Profile? {
        val rows = restGet("/rest/v1/profiles?select=*&id=eq.${enc(id)}&limit=1")
        return if (rows.length() > 0) parseProfile(rows.getJSONObject(0)) else null
    }

    suspend fun otherProfiles(): List<Profile> {
        val me = userId ?: return emptyList()
        val rows = restGet(
            "/rest/v1/profiles?select=*&id=neq.${enc(me)}&order=name.asc"
        )
        val result = mutableListOf<Profile>()
        for (i in 0 until rows.length()) result.add(parseProfile(rows.getJSONObject(i)))
        return result
    }

    suspend fun heartbeat() {
        val me = userId ?: return
        try {
            restSend(
                "PATCH",
                "/rest/v1/profiles?id=eq.${enc(me)}",
                JSONObject().put("last_seen", nowIso()),
                "return=minimal"
            )
        } catch (e: Exception) {
            // Heartbeat gagal tidak boleh mengganggu chat.
        }
    }

    // ---------------------------------------------------------------
    // Messages
    // ---------------------------------------------------------------

    private fun parseMessage(json: JSONObject): Message = Message(
        id = json.optStringOrNull("id"),
        clientId = json.optStringOrNull("client_id"),
        senderId = json.optString("sender_id"),
        receiverId = json.optString("receiver_id"),
        type = json.optString("type").ifBlank { "text" },
        content = if (json.isNull("content")) "" else json.optString("content"),
        imageUrl = json.optStringOrNull("image_url"),
        replyTo = json.optStringOrNull("reply_to"),
        createdAt = json.optString("created_at"),
        editedAt = json.optStringOrNull("edited_at"),
        readAt = json.optStringOrNull("read_at")
    )

    private suspend fun fetchDirection(
        senderId: String,
        receiverId: String,
        beforeIso: String?,
        limit: Int
    ): List<Message> {
        var path = "/rest/v1/messages?select=*" +
            "&sender_id=eq.${enc(senderId)}" +
            "&receiver_id=eq.${enc(receiverId)}" +
            "&order=created_at.desc&limit=$limit"
        if (beforeIso != null) {
            path += "&created_at=lt.${enc(beforeIso)}"
        }
        val rows = restGet(path)
        val result = mutableListOf<Message>()
        for (i in 0 until rows.length()) result.add(parseMessage(rows.getJSONObject(i)))
        return result
    }

    /**
     * Ambil percakapan dua arah seperti web (dua query terpisah lalu digabung),
     * terbaru dulu dibatasi [limit] per arah, hasil urut lama -> baru.
     * [beforeIso] untuk memuat riwayat lebih lama (pagination ke atas).
     */
    suspend fun messages(partnerId: String, beforeIso: String? = null, limit: Int = 120): List<Message> {
        val me = userId ?: return emptyList()
        val sent = fetchDirection(me, partnerId, beforeIso, limit)
        val received = fetchDirection(partnerId, me, beforeIso, limit)
        val byId = LinkedHashMap<String, Message>()
        for (message in sent + received) {
            val key = message.id ?: message.clientId ?: UUID.randomUUID().toString()
            byId[key] = message
        }
        return byId.values.sortedBy { it.createdAt }
    }

    suspend fun lastMessageWith(partnerId: String): Message? {
        val me = userId ?: return null
        val orFilter = "or=(and(sender_id.eq.$me,receiver_id.eq.$partnerId)," +
            "and(sender_id.eq.$partnerId,receiver_id.eq.$me))"
        val rows = restGet(
            "/rest/v1/messages?select=*&$orFilter&order=created_at.desc&limit=1"
        )
        return if (rows.length() > 0) parseMessage(rows.getJSONObject(0)) else null
    }

    suspend fun unreadCountFrom(partnerId: String): Int {
        val me = userId ?: return 0
        ensureFreshToken()
        return withContext(Dispatchers.IO) {
            val path = "/rest/v1/messages?select=id" +
                "&sender_id=eq.${enc(partnerId)}" +
                "&receiver_id=eq.${enc(me)}" +
                "&read_at=is.null"
            val request = requestBuilder(path)
                .header("Prefer", "count=exact")
                .header("Range", "0-0")
                .get()
                .build()
            http.newCall(request).execute().use { response ->
                val range = response.header("Content-Range") ?: return@use 0
                // Format: 0-0/123  atau  */0
                range.substringAfter("/", "0").toIntOrNull() ?: 0
            }
        }
    }

    suspend fun sendText(partnerId: String, content: String, clientId: String, replyTo: String? = null): Message {
        val me = userId ?: throw ApiException("Belum login.")
        val payload = JSONObject()
            .put("client_id", clientId)
            .put("sender_id", me)
            .put("receiver_id", partnerId)
            .put("type", "text")
            .put("content", content)
        if (replyTo != null) payload.put("reply_to", replyTo)
        val body = restSend("POST", "/rest/v1/messages", payload, "return=representation")
        val rows = JSONArray(body)
        if (rows.length() == 0) throw ApiException("Pesan terkirim tapi tidak ada balasan server.")
        return parseMessage(rows.getJSONObject(0))
    }

    suspend fun sendBuzz(partnerId: String, clientId: String): Message {
        val me = userId ?: throw ApiException("Belum login.")
        val payload = JSONObject()
            .put("client_id", clientId)
            .put("sender_id", me)
            .put("receiver_id", partnerId)
            .put("type", "buzz")
            .put("content", "⚡ BUZZ!")
        return try {
            val body = restSend("POST", "/rest/v1/messages", payload, "return=representation")
            parseMessage(JSONArray(body).getJSONObject(0))
        } catch (e: ApiException) {
            // Sama seperti web: bila type buzz ditolak database, fallback teks.
            sendText(partnerId, "⚡ BUZZ!", clientId)
        }
    }

    /**
     * Pesan masuk yang belum dibaca (untuk notifikasi latar).
     * [sinceIso] membatasi hanya pesan pada/setelah waktu itu; pemanggil
     * menyaring ID yang sudah pernah dinotifikasi.
     */
    suspend fun unreadMessages(sinceIso: String? = null, limit: Int = 100): List<Message> {
        val me = userId ?: return emptyList()
        var path = "/rest/v1/messages?select=*" +
            "&receiver_id=eq.${enc(me)}" +
            "&read_at=is.null" +
            "&order=created_at.desc&limit=$limit"
        if (sinceIso != null) {
            path += "&created_at=gte.${enc(sinceIso)}"
        }
        val rows = restGet(path)
        val result = mutableListOf<Message>()
        for (i in 0 until rows.length()) result.add(parseMessage(rows.getJSONObject(i)))
        return result
    }

    // ---------------------------------------------------------------
    // Token FCM perangkat (tabel device_tokens, lihat
    // supabase/migrations/*_device_tokens.sql). RLS: pengguna hanya
    // bisa menulis/menghapus token miliknya sendiri.
    // ---------------------------------------------------------------

    /** Simpan/perbarui token FCM perangkat ini untuk pengguna login. */
    suspend fun upsertDeviceToken(token: String) {
        val me = userId ?: return
        if (token.isBlank()) return
        val payload = JSONObject()
            .put("user_id", me)
            .put("token", token)
            .put("platform", "android")
            .put("updated_at", nowIso())
        restSend(
            "POST",
            "/rest/v1/device_tokens?on_conflict=token",
            payload,
            "resolution=merge-duplicates,return=minimal"
        )
    }

    /** Hapus token FCM perangkat ini (dipanggil saat logout). */
    suspend fun deleteDeviceToken(token: String) {
        if (token.isBlank() || userId == null) return
        ensureFreshToken()
        withContext(Dispatchers.IO) {
            val request = requestBuilder(
                "/rest/v1/device_tokens?token=eq.${enc(token)}"
            ).delete().build()
            execute(request)
        }
    }

    suspend fun markAsRead(partnerId: String) {
        val me = userId ?: return
        try {
            restSend(
                "PATCH",
                "/rest/v1/messages?sender_id=eq.${enc(partnerId)}" +
                    "&receiver_id=eq.${enc(me)}&read_at=is.null",
                JSONObject().put("read_at", nowIso()),
                "return=minimal"
            )
        } catch (e: Exception) {
            // Read receipt gagal tidak fatal.
        }
    }

    // ---------------------------------------------------------------
    // Realtime (WebSocket Phoenix) — best effort, polling jadi cadangan
    // ---------------------------------------------------------------

    @Volatile
    private var realtimeSocket: WebSocket? = null

    @Volatile
    private var realtimeWanted = false

    fun startRealtime(onMessagesChanged: () -> Unit) {
        realtimeWanted = true
        connectRealtime(onMessagesChanged)
    }

    fun stopRealtime() {
        realtimeWanted = false
        realtimeSocket?.close(1000, "logout")
        realtimeSocket = null
    }

    private fun connectRealtime(onMessagesChanged: () -> Unit) {
        val me = userId ?: return
        val token = accessToken ?: return
        realtimeSocket?.close(1000, "reconnect")
        val wsUrl = SupabaseConfig.URL.replaceFirst("https://", "wss://") +
            "/realtime/v1/websocket?apikey=" + SupabaseConfig.ANON_KEY + "&vsn=1.0.0"
        val request = Request.Builder().url(wsUrl).build()
        val topic = "realtime:private-chat-kotlin-$me"
        realtimeSocket = http.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val join = JSONObject()
                    .put("topic", topic)
                    .put("event", "phx_join")
                    .put(
                        "payload", JSONObject()
                            .put(
                                "config", JSONObject()
                                    .put(
                                        "broadcast", JSONObject()
                                            .put("ack", false)
                                            .put("self", false)
                                    )
                                    .put("presence", JSONObject().put("key", me))
                                    .put(
                                        "postgres_changes", JSONArray().put(
                                            JSONObject()
                                                .put("event", "*")
                                                .put("schema", "public")
                                                .put("table", "messages")
                                        )
                                    )
                                    .put("private", false)
                            )
                            .put("access_token", token)
                    )
                    .put("ref", "1")
                webSocket.send(join.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    val json = JSONObject(text)
                    if (json.optString("event") == "postgres_changes") {
                        onMessagesChanged()
                    }
                } catch (e: Exception) {
                    // Abaikan frame yang tidak dikenal.
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                scheduleReconnect(onMessagesChanged)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                scheduleReconnect(onMessagesChanged)
            }
        })
        // Heartbeat Phoenix tiap 25 detik selama socket hidup.
        Thread {
            var ref = 2
            while (realtimeWanted && realtimeSocket != null) {
                try {
                    Thread.sleep(25_000)
                } catch (e: InterruptedException) {
                    break
                }
                val socket = realtimeSocket ?: break
                val heartbeat = JSONObject()
                    .put("topic", "phoenix")
                    .put("event", "heartbeat")
                    .put("payload", JSONObject())
                    .put("ref", (ref++).toString())
                if (!socket.send(heartbeat.toString())) break
            }
        }.apply { isDaemon = true }.start()
    }

    private fun scheduleReconnect(onMessagesChanged: () -> Unit) {
        if (!realtimeWanted) return
        realtimeSocket = null
        Thread {
            try {
                Thread.sleep(5_000)
            } catch (e: InterruptedException) {
                return@Thread
            }
            if (realtimeWanted) {
                // Token mungkin kedaluwarsa; polling tetap jalan selama reconnect.
                connectRealtime(onMessagesChanged)
            }
        }.apply { isDaemon = true }.start()
    }

    companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

        fun nowIso(): String {
            val format = java.text.SimpleDateFormat(
                "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US
            )
            format.timeZone = java.util.TimeZone.getTimeZone("UTC")
            return format.format(java.util.Date())
        }
    }
}
