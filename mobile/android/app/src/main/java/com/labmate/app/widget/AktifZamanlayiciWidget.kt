package com.labmate.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import com.labmate.app.MainActivity
import com.labmate.app.R
import com.labmate.app.logic.TimerStore

/**
 * "Aktif Zamanlayıcı" Widget'ı:
 * Cihaz ana ekranında çalışan kuluçka/deney zamanlayıcısını ve geri sayımı gösterir.
 * Dokunulduğunda doğrudan uygulamadaki ilgili projeye veya zamanlayıcı ekranına gider.
 */
class AktifZamanlayiciWidget : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (id in appWidgetIds) {
            appWidgetManager.updateAppWidget(id, buildRemoteViews(context))
        }
    }

    companion object {
        fun buildRemoteViews(context: Context): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_aktif_zamanlayici)
            val ringing = com.labmate.app.logic.receiver.AlarmService.ringingAlarm.value
            if (ringing != null) {
                views.setViewVisibility(R.id.widget_timer_chronometer, View.GONE)
                views.setViewVisibility(R.id.widget_timer_remaining_min, View.GONE)
                views.setViewVisibility(R.id.widget_timer_label, View.VISIBLE)
                views.setViewVisibility(R.id.widget_timer_empty, View.VISIBLE)
                val baslik = if (ringing.label.isBlank() || ringing.label.equals("Zamanlayıcı", ignoreCase = true)) {
                    "🚨 SÜRE BİTTİ!"
                } else {
                    "🚨 ${ringing.label.uppercase()} BİTTİ!"
                }
                views.setTextViewText(R.id.widget_timer_label, baslik)
                views.setTextViewText(R.id.widget_timer_empty, "Alarmı kapatmak için dokunun")

                val dismissIntent = Intent(context, com.labmate.app.logic.receiver.TimerReceiver::class.java).apply {
                    action = com.labmate.app.logic.receiver.TimerReceiver.ACTION_DISMISS
                    putExtra("TIMER_ID", ringing.timerId)
                }
                val pi = PendingIntent.getBroadcast(
                    context,
                    105,
                    dismissIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_timer_root, pi)
                return views
            }

            val timers = TimerStore.loadTimers(context)
            val now = System.currentTimeMillis()
            val active = timers.filter { it.endTime > now }.minByOrNull { it.endTime }

            if (active != null) {
                val kalanMs = (active.endTime - now).coerceAtLeast(0L)
                views.setViewVisibility(R.id.widget_timer_chronometer, View.VISIBLE)
                views.setViewVisibility(R.id.widget_timer_remaining_min, View.GONE)
                views.setViewVisibility(R.id.widget_timer_empty, View.GONE)

                val temizEtiket = active.label.trim()
                val isimsizMi = temizEtiket.isEmpty() ||
                    temizEtiket.equals("Hızlı Zamanlayıcı", ignoreCase = true) ||
                    temizEtiket.equals("Zamanlayıcı", ignoreCase = true)

                if (isimsizMi) {
                    views.setViewVisibility(R.id.widget_timer_label, View.GONE)
                } else {
                    views.setViewVisibility(R.id.widget_timer_label, View.VISIBLE)
                    views.setTextViewText(R.id.widget_timer_label, temizEtiket)
                }

                // Chronometer ayarla: SystemClock.elapsedRealtime() farkı ile canlı geri sayım
                val base = SystemClock.elapsedRealtime() + kalanMs
                views.setChronometer(R.id.widget_timer_chronometer, base, null, true)

                val intent = Intent(context, MainActivity::class.java).apply {
                    action = "com.labmate.app.ACTION_WIDGET_TIMER"
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    if (!active.projectId.isNullOrBlank()) {
                        putExtra(WidgetDeepLink.EXTRA_PROJE_ID, active.projectId)
                    }
                }
                val pi = PendingIntent.getActivity(
                    context,
                    105,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_timer_root, pi)
            } else {
                views.setViewVisibility(R.id.widget_timer_chronometer, View.GONE)
                views.setViewVisibility(R.id.widget_timer_remaining_min, View.GONE)
                views.setViewVisibility(R.id.widget_timer_empty, View.VISIBLE)
                views.setViewVisibility(R.id.widget_timer_label, View.VISIBLE)
                views.setTextViewText(R.id.widget_timer_label, "Hızlı Zamanlayıcı")
                views.setTextViewText(R.id.widget_timer_empty, "+ Projeden bağımsız sayaç başlat")

                // Aktif zamanlayıcı yokken tıklanınca projeden bağımsız hızlı sayaç oluşturma diyalogunu aç
                val intent = Intent(context, MainActivity::class.java).apply {
                    action = WidgetDeepLink.ACTION_WIDGET_TIMER_CREATE
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(WidgetDeepLink.EXTRA_TIMER_CREATE, true)
                }
                val pi = PendingIntent.getActivity(
                    context,
                    105,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_timer_root, pi)
            }
            return views
        }
    }
}
