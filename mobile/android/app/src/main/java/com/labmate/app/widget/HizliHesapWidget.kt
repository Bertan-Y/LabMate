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
 * "Hızlı Hesap" Widget'ı:
 * 1x1 kare ikon formatında; tıklandığında uygulamayı doğrudan kimyasal hesap/molarite
 * sihirbazını başlatacak şekilde açar.
 */
class HizliHesapWidget : AppWidgetProvider() {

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
            val views = RemoteViews(context.packageName, R.layout.widget_hizli_hesap)
            val intent = Intent(context, MainActivity::class.java).apply {
                action = WidgetDeepLink.ACTION_WIDGET_CALC
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(WidgetDeepLink.EXTRA_CALC, true)
            }
            val pi = PendingIntent.getActivity(
                context,
                106,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_calc_root, pi)
            return views
        }
    }
}
