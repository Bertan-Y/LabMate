package com.labmate.app.logic.emergency

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import com.labmate.app.MainActivity

/**
 * Acil Durum bildirimlerini oluşturan ve gönderen yardımcı sınıf.
 *
 *  - Kırmızı ikonlu, yüksek öncelikli bildirim (IMPORTANCE_HIGH → Heads-up)
 *  - Sistem alarm sesi (TYPE_ALARM) ile çalar
 *  - Deep Link üzerinden doğrudan ilgili nota yönlendirir
 */
object EmergencyNotificationHelper {

    private const val CHANNEL_ID = "labmate_emergency_channel"
    private const val CHANNEL_NAME = "Acil Durum Uyarıları"
    private const val GROUP_KEY = "labmate_emergency_group"

    /**
     * Bildirim kanalını oluşturur. Uygulama her başlatıldığında çağrılmalıdır.
     */
    fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val alarmSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)

            val audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Laboratuvar acil durum ve karantina bildirimleri"
                setSound(alarmSound, audioAttributes)
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 500, 200, 500, 200, 500)
                enableLights(true)
                lightColor = android.graphics.Color.RED
                setBypassDnd(true) // Rahatsız Etme modunu geç
            }

            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    /**
     * Acil durum bildirimi gönderir.
     *
     * @param projectId   Projenin ID'si (Deep Link için)
     * @param noteIndex   Lab defterindeki notun index numarası (Deep Link için)
     * @param title       Bildirimin başlığı
     * @param description Bildirimin açıklama metni
     */
    fun showEmergencyNotification(
        context: Context,
        projectId: String,
        noteIndex: Int,
        title: String,
        description: String
    ) {
        createNotificationChannel(context)

        // Deep Link Intent — uygulama kapalı olsa bile doğrudan nota yönlendirir
        val deepLinkIntent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = android.net.Uri.parse("labmate://project/$projectId/note/$noteIndex")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            noteIndex, // Her not için benzersiz request code
            deepLinkIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val alarmSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_alert) // Sistem uyarı ikonu (kırmızı çerçeve)
            .setContentTitle("🚨 Acil Durum: $title")
            .setContentText(description)
            .setStyle(NotificationCompat.BigTextStyle().bigText(description))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setSound(alarmSound)
            .setVibrate(longArrayOf(0, 500, 200, 500, 200, 500))
            .setColor(android.graphics.Color.RED) // Bildirim ikon tonu kırmızı
            .setColorized(true)
            .setGroup(GROUP_KEY)
            .setDefaults(NotificationCompat.DEFAULT_LIGHTS)
            .setFullScreenIntent(pendingIntent, true) // Ekranı uyandır
            .build()

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify("emergency_${projectId}_$noteIndex".hashCode(), notification)
    }
}
