package com.labmate.app.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.labmate.app.R
import java.util.concurrent.TimeUnit

/**
 * Widget'lari onbellekten yeniler ve saatlik yenileme isini planlar.
 * tum cagrilari hata yutucu ile sarilidir; repository akisini asla dusurmez.
 */
object WidgetUpdater {
    private const val WORK_NAME = "LabMateWidgetRefreshWork"
    private const val PERIYOT_DK = 60L

    fun updateWidgets(context: Context) {
        try {
            val manager = AppWidgetManager.getInstance(context) ?: return
            guncelle(context, manager, YapilacaklarWidget::class.java, true) { id ->
                YapilacaklarWidget.buildRemoteViews(context, id)
            }
            guncelle(context, manager, ProjelerWidget::class.java, true) { id ->
                ProjelerWidget.buildRemoteViews(context, id)
            }
            guncelle(context, manager, OrnekTaraWidget::class.java, false) {
                OrnekTaraWidget.buildRemoteViews(context)
            }
            guncelle(context, manager, HizliHesapWidget::class.java, false) {
                HizliHesapWidget.buildRemoteViews(context)
            }
            guncelle(context, manager, AktifZamanlayiciWidget::class.java, false) {
                AktifZamanlayiciWidget.buildRemoteViews(context)
            }
            val bugunIds = manager.getAppWidgetIds(ComponentName(context, BugunWidget::class.java))
            if (bugunIds != null && bugunIds.isNotEmpty()) {
                for (id in bugunIds) {
                    manager.updateAppWidget(id, BugunWidget.buildRemoteViews(context, id))
                }
                manager.notifyAppWidgetViewDataChanged(bugunIds, R.id.widget_today_list)
            }
        } catch (e: Exception) {
            // Best-effort: widget guncelleme repository akisini dusurmez.
        }
    }

    private fun guncelle(
        context: Context,
        manager: AppWidgetManager,
        sinif: Class<*>,
        hasList: Boolean = true,
        remoteViews: (Int) -> RemoteViews
    ) {
        val ids = manager.getAppWidgetIds(ComponentName(context, sinif))
        if (ids == null || ids.isEmpty()) return
        for (id in ids) {
            manager.updateAppWidget(id, remoteViews(id))
        }
        if (hasList) {
            manager.notifyAppWidgetViewDataChanged(ids, R.id.widget_list)
        }
    }

    fun schedule(context: Context) {
        try {
            val istek = PeriodicWorkRequestBuilder<RefreshWorker>(PERIYOT_DK, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                istek
            )
        } catch (e: Exception) {
            // Best-effort: yenileme isi planlanamazsa widget'lar statik kalir.
        }
    }

    /**
     * Ana ekrana widget sabitleme (Pin AppWidget) istegi gonderir.
     * Ozellikle Huawei (HarmonyOS / EMUI) ve diger OEM baslaticilarda
     * widget secicide bulamama veya onbellege takilma sorununa karsi
     * uygulama icinden tek dokunusla ana ekrana ekleme imkani saglar.
     */
    fun requestPinWidget(context: Context, providerClass: Class<*>): Boolean {
        return try {
            val manager = AppWidgetManager.getInstance(context) ?: return false
            if (!manager.isRequestPinAppWidgetSupported) return false
            val provider = ComponentName(context, providerClass)
            manager.requestPinAppWidget(provider, null, null)
        } catch (e: Exception) {
            false
        }
    }

    /** Saatlik periyot: onbellekteki veriyle list adapter'lari tazeler. */
    class RefreshWorker(
        context: Context,
        workerParams: WorkerParameters
    ) : CoroutineWorker(context, workerParams) {

        override suspend fun doWork(): Result {
            val context = applicationContext
            return try {
                if (WidgetCache.okuIcerik(context) != null) {
                    WidgetUpdater.updateWidgets(context)
                }
                Result.success()
            } catch (e: Exception) {
                Result.retry()
            }
        }
    }
}
