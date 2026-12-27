package com.masdien.privatechat

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.RingtoneManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import org.json.JSONArray

/**
 * Notifikasi pesan masuk ala aplikasi chat, via push FCM sungguhan
 * (lihat Fcm.kt + supabase/functions/send-push-notification).
 *
 * Versi 2.3 memakai foreground service polling dengan notifikasi
 * persisten "Private Chat aktif" — itu ditolak Mas Dien, jadi sejak
 * 2.4 tidak ada lagi layanan latar/notifikasi persisten: notifikasi
 * hanya muncul saat pesan benar-benar masuk, dikirim server lewat FCM.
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
    const val EXTRA_PARTNER_ID = "partner_id"
    private const val GROUP_KEY = "private_chat_pesan"
    private const val SUMMARY_ID = 9001
    private const val PREFS = "private_chat_notifications"
    private const val KEY_LINES_PREFIX = "push_lines_"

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
        manager.createNotificationChannel(messages)
        // Bersihkan channel layanan persisten peninggalan v2.3.
        manager.deleteNotificationChannel("layanan_pesan")
    }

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
     * Satu pesan push masuk dari [partnerId]: tambahkan cuplikannya ke
     * daftar tersimpan pengirim itu lalu tampilkan/perbarui notifikasi
     * ringkasannya ("3 pesan baru" + daftar cuplikan), bukan spam
     * satu-satu. Daftar dibersihkan saat notifikasi diketuk/dibuka.
     */
    fun notifyPushMessage(
        context: Context,
        partnerId: String,
        senderName: String,
        preview: String
    ) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = KEY_LINES_PREFIX + partnerId
        val lines = mutableListOf<String>()
        try {
            val saved = JSONArray(prefs.getString(key, "[]") ?: "[]")
            for (i in 0 until saved.length()) lines.add(saved.optString(i))
        } catch (e: Exception) {
            // Daftar rusak: mulai dari kosong.
        }
        lines.add(preview)
        while (lines.size > 20) lines.removeAt(0)
        prefs.edit().putString(key, JSONArray(lines).toString()).apply()

        val sendersWithLines = prefs.all.keys.count {
            it.startsWith(KEY_LINES_PREFIX)
        }
        notifyMessages(context, partnerId, senderName, lines, sendersWithLines)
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
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(KEY_LINES_PREFIX + partnerId).apply()
    }
}
