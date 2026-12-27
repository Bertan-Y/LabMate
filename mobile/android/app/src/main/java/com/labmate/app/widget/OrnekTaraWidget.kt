package com.labmate.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.labmate.app.MainActivity
import com.labmate.app.R

/**
 * "Örnek Tara" kucuk kart widget'i: veri okumaz; tiklama uygulamayi acar ve
 * `widget_scan` extra'i ile tarama popup'inin gosterilmesini tetikler.
 */
class OrnekTaraWidget : AppWidgetProvider() {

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
            val views = RemoteViews(context.packageName, R.layout.widget_ornek_tara)
            val intent = Intent(context, MainActivity::class.java).apply {
                action = "com.labmate.app.ACTION_WIDGET_SCAN"
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(WidgetDeepLink.EXTRA_SCAN, true)
            }
            val tiklama = PendingIntent.getActivity(
                context,
                3,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_tara_root, tiklama)
            return views
        }
    }
}
