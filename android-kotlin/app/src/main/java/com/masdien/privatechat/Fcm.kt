package com.masdien.privatechat

import android.content.Context
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/**
 * Push notifikasi FCM (Firebase Cloud Messaging).
 *
 * Aktif hanya bila google-services.json ada saat build
 * (BuildConfig.FCM_ENABLED=true, lihat app/build.gradle.kts). Tanpa file
 * itu Firebase tidak pernah diinisialisasi dan semua fungsi di sini
 * langsung berhenti — build/aplikasi tetap aman, hanya tanpa push.
 *
 * Alur: server (Supabase Edge Function send-push-notification) mengirim
 * pesan data-only prioritas tinggi berisi sender_id, sender_name,
 * preview, message_id, type. Service ini menampilkannya memakai
 * Notifier yang sama dengan v2.3 (nama pengirim, cuplikan, bunyi/getar,
 * ketuk membuka ruang chat pengirim).
 */
object FcmTokenManager {

    private const val PREFS = "private_chat_fcm"
    private const val KEY_TOKEN = "fcm_token"

    val enabled: Boolean get() = BuildConfig.FCM_ENABLED

    fun cachedToken(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_TOKEN, null)

    private fun cacheToken(context: Context, token: String?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_TOKEN, token).apply()
    }

    /**
     * Ambil token FCM perangkat ini dan simpan ke Supabase
     * (tabel device_tokens) untuk pengguna yang sedang login.
     * Dipanggil tiap masuk aplikasi; aman dipanggil berulang.
     */
    fun register(context: Context) {
        if (!enabled) return
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val token = FirebaseMessaging.getInstance().token.await()
                cacheToken(appContext, token)
                val api = SupabaseApi(appContext)
                if (api.isLoggedIn) api.upsertDeviceToken(token)
            } catch (e: Exception) {
                // Tanpa Play Services / jaringan: push dicoba lagi
                // saat aplikasi dibuka berikutnya, chat tetap jalan.
            }
        }
    }

    /** Token berubah (onNewToken): perbarui cache + Supabase. */
    fun onTokenRefreshed(context: Context, token: String) {
        if (!enabled) return
        val appContext = context.applicationContext
        cacheToken(appContext, token)
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val api = SupabaseApi(appContext)
                if (api.isLoggedIn) api.upsertDeviceToken(token)
            } catch (e: Exception) {
                // Akan disinkronkan ulang oleh register() saat app dibuka.
            }
        }
    }

    /**
     * Logout: hapus token dari Supabase (supaya HP ini tidak lagi
     * menerima push untuk akun yang keluar) dan invalidasi token FCM.
     * Harus dipanggil SEBELUM sesi Supabase dibersihkan.
     */
    suspend fun unregister(context: Context) {
        if (!enabled) return
        val appContext = context.applicationContext
        val token = cachedToken(appContext)
        try {
            if (token != null) SupabaseApi(appContext).deleteDeviceToken(token)
        } catch (e: Exception) {
            // Server tidak terjangkau: token basi dibersihkan server
            // pengirim saat FCM menjawab UNREGISTERED.
        }
        try {
            FirebaseMessaging.getInstance().deleteToken().await()
        } catch (e: Exception) {
        }
        cacheToken(appContext, null)
    }
}

class PrivateChatMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        FcmTokenManager.onTokenRefreshed(this, token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        val senderId = data["sender_id"]?.takeIf { it.isNotBlank() } ?: return
        val api = SupabaseApi(applicationContext)
        // Abaikan bila belum login atau pesan dari diri sendiri
        // (mis. token lama masih terdaftar untuk akun lain).
        if (!api.isLoggedIn || senderId == api.userId) return
        // Jangan notifikasi ruang chat yang sedang dibuka/dibaca.
        if (AppVisibility.inForeground &&
            AppVisibility.activePartnerId == senderId
        ) return

        val senderName = data["sender_name"]?.takeIf { it.isNotBlank() }
            ?: "Private Chat"
        val preview = data["preview"]?.takeIf { it.isNotBlank() }
            ?: previewForType(data["type"])
        Notifier.notifyPushMessage(this, senderId, senderName, preview)
    }

    private fun previewForType(type: String?): String = when (type) {
        "buzz" -> "⚡ Buzz!"
        "image" -> "📷 Foto"
        "sticker" -> "🧸 Stiker"
        "video" -> "🎬 Video"
        "file" -> "📎 Berkas"
        else -> "Pesan baru"
    }
}
