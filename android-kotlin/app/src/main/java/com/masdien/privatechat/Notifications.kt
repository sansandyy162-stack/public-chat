package com.masdien.privatechat

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.BitmapFactory
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Notifikasi pesan masuk ala aplikasi chat, tanpa FCM:
 * foreground service ringan memeriksa pesan belum dibaca di Supabase
 * (sesi login tersimpan) tiap ~20 detik, lalu memunculkan notifikasi
 * lokal. Push FCM sungguhan butuh proyek Firebase + server pengirim,
 * jadi jalur ini yang bisa jalan sekarang tanpa akun/kredensial baru.
 */

object AppVisibility {
    /** true saat aplikasi di latar depan (MainActivity onResume/onPause). */
    @Volatile var inForeground: Boolean = false

    /** Partner yang ruang chatnya sedang dibuka, null bila tidak ada. */
    @Volatile var activePartnerId: String? = null
}

/** Tujuan navigasi dari ketukan notifikasi, dibaca PrivateChatApp. */
object NotificationNav {
    var pendingPartnerId by mutableStateOf<String?>(null)
}

object Notifier {
    const val CHANNEL_MESSAGES = "pesan_masuk"
    const val CHANNEL_SERVICE = "layanan_pesan"
    const val EXTRA_PARTNER_ID = "partner_id"
    private const val GROUP_KEY = "private_chat_pesan"
    private const val SUMMARY_ID = 9001

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val messages = NotificationChannel(
            CHANNEL_MESSAGES,
            "Pesan masuk",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Notifikasi pesan baru dari lawan chat"
            enableVibration(true)
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                null
            )
        }
        val service = NotificationChannel(
            CHANNEL_SERVICE,
            "Layanan penerima pesan",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Menjaga Private Chat tetap menerima pesan saat aplikasi ditutup"
            setShowBadge(false)
        }
        manager.createNotificationChannel(messages)
        manager.createNotificationChannel(service)
    }

    fun persistentNotification(context: Context) =
        NotificationCompat.Builder(context, CHANNEL_SERVICE)
            .setSmallIcon(R.drawable.ic_stat_message)
            .setContentTitle("Private Chat aktif")
            .setContentText("Menerima pesan baru")
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openAppIntent(context, null))
            .build()

    fun openAppIntent(context: Context, partnerId: String?): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (partnerId != null) putExtra(EXTRA_PARTNER_ID, partnerId)
        }
        return PendingIntent.getActivity(
            context,
            partnerId?.hashCode() ?: 0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /**
     * Tampilkan/perbarui notifikasi untuk satu pengirim. [lines] adalah
     * cuplikan pesan terbaru dari pengirim itu (lama -> baru).
     */
    fun notifyMessages(
        context: Context,
        partnerId: String,
        senderName: String,
        lines: List<String>,
        totalSenders: Int
    ) {
        ensureChannels(context)
        val count = lines.size
        val latest = lines.lastOrNull() ?: "Pesan baru"
        val style = NotificationCompat.InboxStyle()
            .setBigContentTitle(senderName)
            .setSummaryText(if (count > 1) "$count pesan baru" else "Pesan baru")
        lines.takeLast(6).forEach { style.addLine(it) }

        val largeIcon = try {
            BitmapFactory.decodeResource(context.resources, R.drawable.ic_launcher)
        } catch (e: Exception) {
            null
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_stat_message)
            .setLargeIcon(largeIcon)
            .setContentTitle(senderName)
            .setContentText(if (count > 1) "$count pesan baru · $latest" else latest)
            .setStyle(style)
            .setNumber(count)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_VIBRATE)
            .setGroup(GROUP_KEY)
            .setContentIntent(openAppIntent(context, partnerId))
            .build()
        try {
            NotificationManagerCompat.from(context)
                .notify(partnerId.hashCode(), notification)
        } catch (e: SecurityException) {
            // Izin notifikasi belum diberikan; jangan crash.
        }

        if (totalSenders > 1) {
            val summary = NotificationCompat.Builder(context, CHANNEL_MESSAGES)
                .setSmallIcon(R.drawable.ic_stat_message)
                .setContentTitle("Private Chat")
                .setContentText("Pesan baru dari $totalSenders chat")
                .setGroup(GROUP_KEY)
                .setGroupSummary(true)
                .setAutoCancel(true)
                .setContentIntent(openAppIntent(context, null))
                .build()
            try {
                NotificationManagerCompat.from(context).notify(SUMMARY_ID, summary)
            } catch (e: SecurityException) {
            }
        }
    }

    fun cancelForPartner(context: Context, partnerId: String) {
        NotificationManagerCompat.from(context).cancel(partnerId.hashCode())
    }
}

/**
 * Layanan latar penerima pesan. Polling REST tiap 20 detik memakai sesi
 * tersimpan; hanya pesan belum dibaca yang lebih baru dari watermark
 * (dan belum pernah dinotifikasi) yang dimunculkan.
 */
class MessageNotificationService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var api: SupabaseApi

    // Cuplikan per pengirim selama service hidup, untuk ringkasan grup.
    private val linesBySender = mutableMapOf<String, MutableList<String>>()
    private val nameCache = mutableMapOf<String, String>()

    override fun onCreate() {
        super.onCreate()
        api = SupabaseApi(applicationContext)
        Notifier.ensureChannels(this)
        val notification = Notifier.persistentNotification(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                SERVICE_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(SERVICE_NOTIFICATION_ID, notification)
        }
        scope.launch { pollLoop() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!api.isLoggedIn) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun pollLoop() {
        while (scope.isActive) {
            try {
                if (!api.isLoggedIn) {
                    stopSelf()
                    return
                }
                checkNewMessages()
            } catch (e: Exception) {
                // Jaringan/server bermasalah: coba lagi putaran berikutnya.
            }
            delay(POLL_INTERVAL_MS)
        }
    }

    private suspend fun checkNewMessages() {
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val watermark = prefs.getString(KEY_WATERMARK, null)
        if (watermark == null) {
            // Sinkron awal: tandai semua pesan lama sebagai sudah diketahui,
            // jangan notifikasi riwayat lama saat pertama login/update.
            val existing = api.unreadMessages(limit = 100)
            val ids = existing.mapNotNull { it.id }.toSet()
            val latest = existing.maxOfOrNull { it.createdAt } ?: SupabaseApi.nowIso()
            prefs.edit()
                .putString(KEY_WATERMARK, latest)
                .putStringSet(KEY_NOTIFIED_IDS, ids)
                .apply()
            return
        }

        val notifiedIds = prefs.getStringSet(KEY_NOTIFIED_IDS, emptySet())
            ?.toMutableSet() ?: mutableSetOf()
        val since: String = watermark ?: return
        val fresh = api.unreadMessages(sinceIso = since, limit = 100)
            .filter { it.id != null && it.id !in notifiedIds }
            .sortedBy { it.createdAt }
        if (fresh.isEmpty()) return

        var newWatermark = since
        val bySender = fresh.groupBy { it.senderId }
        for ((senderId, messages) in bySender) {
            messages.forEach { msg ->
                msg.id?.let { notifiedIds.add(it) }
                if (msg.createdAt > newWatermark) newWatermark = msg.createdAt
            }
            // Jangan notifikasi ruang chat yang sedang dibuka/dibaca.
            if (AppVisibility.inForeground &&
                AppVisibility.activePartnerId == senderId
            ) {
                linesBySender.remove(senderId)
                continue
            }
            val name = nameCache[senderId]
                ?: api.profileById(senderId)?.name?.also { nameCache[senderId] = it }
                ?: "Private Chat"
            val lines = linesBySender.getOrPut(senderId) { mutableListOf() }
            messages.forEach { lines.add(previewOf(it)) }
            while (lines.size > 20) lines.removeAt(0)
            Notifier.notifyMessages(
                context = this,
                partnerId = senderId,
                senderName = name,
                lines = lines.toList(),
                totalSenders = bySender.size
            )
        }
        // Batasi daftar ID tersimpan supaya tidak tumbuh tanpa batas.
        val trimmed = if (notifiedIds.size > 200) {
            notifiedIds.toList().takeLast(200).toSet()
        } else {
            notifiedIds
        }
        prefs.edit()
            .putString(KEY_WATERMARK, newWatermark)
            .putStringSet(KEY_NOTIFIED_IDS, trimmed)
            .apply()
    }

    private fun previewOf(message: Message): String = when {
        message.type == "buzz" || message.content.trim() == "⚡ BUZZ!" -> "⚡ Buzz!"
        message.type == "image" -> "📷 Foto"
        message.type == "sticker" -> "🧸 Stiker"
        message.type == "video" -> "🎬 Video"
        message.type == "file" -> "📎 Berkas"
        message.content.isNotBlank() -> message.content.trim()
        !message.imageUrl.isNullOrBlank() -> "📷 Foto"
        else -> "Pesan baru"
    }

    companion object {
        private const val SERVICE_NOTIFICATION_ID = 9000
        private const val POLL_INTERVAL_MS = 20_000L
        private const val PREFS = "private_chat_notifications"
        private const val KEY_WATERMARK = "watermark"
        private const val KEY_NOTIFIED_IDS = "notified_ids"

        fun start(context: Context) {
            val intent = Intent(context, MessageNotificationService::class.java)
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: Exception) {
                // Android membatasi start FGS dari latar belakang pada
                // sebagian situasi; service akan dicoba lagi saat app dibuka.
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, MessageNotificationService::class.java))
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().clear().apply()
        }
    }
}

/** Hidupkan lagi layanan penerima pesan setelah HP restart / app di-update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) return
        if (SupabaseApi(context).isLoggedIn) {
            MessageNotificationService.start(context)
        }
    }
}
