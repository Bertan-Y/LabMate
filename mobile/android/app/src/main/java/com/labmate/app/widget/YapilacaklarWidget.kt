package com.labmate.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.labmate.app.MainActivity
import com.labmate.app.R

/**
 * "Yapılacaklar" yatay dikdortgen widget'i: kullaniciya atanmis tamamlanmamis
 * gorevleri onbellekten listeleyir; satir tiklamasi gorev detayina gider.
 */
class YapilacaklarWidget : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (id in appWidgetIds) {
            appWidgetManager.updateAppWidget(id, buildRemoteViews(context, id))
            appWidgetManager.notifyAppWidgetViewDataChanged(id, R.id.widget_list)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle?
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        appWidgetManager.updateAppWidget(appWidgetId, buildRemoteViews(context, appWidgetId))
        appWidgetManager.notifyAppWidgetViewDataChanged(appWidgetId, R.id.widget_list)
    }

    companion object {
        fun buildRemoteViews(context: Context, appWidgetId: Int = 0): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_yapilacaklar)
            val serviceIntent = Intent(context, YapilacaklarWidgetService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
            }
            views.setRemoteAdapter(R.id.widget_list, serviceIntent)
            views.setEmptyView(R.id.widget_list, R.id.widget_empty)
            views.setPendingIntentTemplate(R.id.widget_list, satirSablonu(context))
            val anaEkranTiklama = uygulamaAcSablonu(context, 101)
            views.setOnClickPendingIntent(R.id.widget_header, anaEkranTiklama)
            views.setOnClickPendingIntent(R.id.widget_empty, anaEkranTiklama)
            return views
        }

        private fun satirSablonu(context: Context): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                action = "com.labmate.app.ACTION_WIDGET_TODO"
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            // Android 12+ (API 31+): ListView fillInIntent extra'larinin (EXTRA_PROJE_ID,
            // EXTRA_GOREV_ID) birlestirilebilmesi icin sablon PendingIntent MUTABLE olmalidir.
            val mutabilityFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_MUTABLE
            } else {
                0
            }
            return PendingIntent.getActivity(
                context,
                1,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or mutabilityFlag
            )
        }

        private fun uygulamaAcSablonu(context: Context, requestCode: Int): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                action = "com.labmate.app.ACTION_WIDGET_OPEN_$requestCode"
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            return PendingIntent.getActivity(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}

class YapilacaklarWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        YapilacaklarListFactory(applicationContext)
}

private class YapilacaklarListFactory(
    private val context: Context
) : RemoteViewsService.RemoteViewsFactory {

    private var satirlar: List<WidgetGorev> = emptyList()

    override fun onCreate() = yenile()

    override fun onDataSetChanged() = yenile()

    override fun onDestroy() {
        satirlar = emptyList()
    }

    override fun getCount(): Int = satirlar.size

    override fun getViewAt(position: Int): RemoteViews? {
        val gorev = satirlar.getOrNull(position) ?: return null
        val views = RemoteViews(context.packageName, R.layout.item_widget_yapilacaklar)
        views.setTextViewText(R.id.item_gorev_ad, gorev.gorevAdi)
        views.setTextViewText(R.id.item_gorev_alt, altMetin(gorev))
        val doldur = Intent().apply {
            putExtra(WidgetDeepLink.EXTRA_PROJE_ID, gorev.projeId)
            putExtra(WidgetDeepLink.EXTRA_GOREV_ID, gorev.gorevId)
        }
        views.setOnClickFillInIntent(R.id.item_gorev_satir, doldur)
        return views
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = 1

    override fun getItemId(position: Int): Long =
        satirlar.getOrNull(position)?.gorevId?.hashCode()?.toLong() ?: position.toLong()

    override fun hasStableIds(): Boolean = true

    private fun altMetin(gorev: WidgetGorev): String =
        if (gorev.bitisTarihi.isNullOrBlank()) gorev.projeAdi
        else "${gorev.projeAdi} · ${gorev.bitisTarihi}"

    private fun yenile() {
        satirlar = WidgetCache.okuIcerik(context)
            ?.let { WidgetCache.widgetGorevleri(it) }
            ?: emptyList()
    }
}
