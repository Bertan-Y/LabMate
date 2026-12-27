package com.labmate.app.notifications

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.labmate.app.MainActivity
import com.labmate.app.R
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.ZoneOffset

object NotificationHelper {

    fun notifyPostponementEvent(
        context: Context,
        title: String,
        message: String,
        projectId: String,
        taskId: String = ""
    ) {
        try {
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channelId = "planner_notifications"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    channelId,
                    "Deney Planlayıcı Bildirimleri",
                    NotificationManager.IMPORTANCE_HIGH
                )
                notificationManager.createNotificationChannel(channel)
            }
            val activityIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("NAV_PROJECT_ID", projectId)
                if (taskId.isNotBlank()) putExtra("TARGET_TASK_ID", taskId)
            }
            val notifId = (projectId + taskId + System.currentTimeMillis().toString()).hashCode()
            val pendingIntent = PendingIntent.getActivity(
                context,
                notifId,
                activityIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()
            notificationManager.notify(notifId, notification)
        } catch (e: Exception) {
            Log.w("NotificationHelper", "Bildirim gösterilemedi: ${e.message}")
        }
    }

    fun scheduleReminder(context: Context, taskId: String, taskTitle: String, dateStr: String, reminderCode: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, TaskReminderReceiver::class.java).apply {
            putExtra("TASK_ID", taskId)
            putExtra("TASK_TITLE", taskTitle)
        }

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            taskId.hashCode() + reminderCode.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val triggerAt = calculateTriggerTime(dateStr, reminderCode)
        if (triggerAt > System.currentTimeMillis()) {
            try {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAt,
                    pendingIntent
                )
                Log.d("NotificationHelper", "Scheduled reminder for $taskTitle at $triggerAt")
            } catch (e: SecurityException) {
                // Handle cases where SCHEDULE_EXACT_ALARM is not granted on Android 12+
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAt,
                    pendingIntent
                )
            }
        }
    }

    fun cancelReminder(context: Context, taskId: String, reminderCode: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, TaskReminderReceiver::class.java)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            taskId.hashCode() + reminderCode.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pendingIntent)
    }

    private fun calculateTriggerTime(dateStr: String, reminderCode: String): Long {
        val formatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
        // Default task time to 09:00 if only date is provided
        val fullDateStr = if (dateStr.length <= 10) "$dateStr 09:00" else dateStr
        val dateTime = LocalDateTime.parse(fullDateStr, formatter)
        
        val offset = when (reminderCode) {
            "10m" -> 10L * 60 * 1000
            "1h" -> 60L * 60 * 1000
            "1d" -> 24L * 60 * 60 * 1000
            "15d" -> 15L * 24 * 60 * 60 * 1000
            "1m" -> 30L * 24 * 60 * 60 * 1000
            else -> 0L
        }

        return dateTime.toInstant(ZoneOffset.UTC).toEpochMilli() - offset
    }
}
