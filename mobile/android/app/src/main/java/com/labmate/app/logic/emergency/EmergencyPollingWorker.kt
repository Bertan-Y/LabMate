package com.labmate.app.logic.emergency

import android.content.Context
import android.util.Log
import androidx.work.*
import com.labmate.app.logic.DriveAuthManager
import com.labmate.app.logic.DriveManager
import java.util.concurrent.TimeUnit

/**
 * Google Drive üzerindeki alerts.json dosyasını arka planda periyodik olarak sorgulayan WorkManager Worker'ı.
 */
class EmergencyPollingWorker(
    context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result {
        Log.d("EmergencyWorker", "Polling worker started execution")
        
        val context = applicationContext
        DriveAuthManager.attach(context)

        if (!DriveAuthManager.isAuthorized()) {
            Log.d("EmergencyWorker", "No Drive account authorized. Polling skipped.")
            return Result.success()
        }

        val driveManager = DriveManager(context)

        if (!driveManager.isReady()) {
            Log.w("EmergencyWorker", "Drive service failed to setup. Skipping.")
            return Result.retry()
        }

        EmergencySyncManager.pollEmergencyAlerts(context, driveManager)
        
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "LabMateEmergencyPollingWork"

        /**
         * Arka plan acil durum dinleme görevini başlatır (Her 15 dakikada bir çalışır - Android standardı).
         */
        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val workRequest = PeriodicWorkRequestBuilder<EmergencyPollingWorker>(
                15, TimeUnit.MINUTES // Minimum standard periodic interval allowed by Android
            )
                .setConstraints(constraints)
                .setBackoffCriteria(
                    BackoffPolicy.LINEAR,
                    WorkRequest.MIN_BACKOFF_MILLIS,
                    TimeUnit.MILLISECONDS
                )
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                workRequest
            )
            Log.d("EmergencyWorker", "Scheduled periodic emergency polling work.")
        }

        /**
         * Test veya anlık çalıştırma için tek seferlik (One-Time) sorgulama tetikler.
         */
        fun enqueueImmediate(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val workRequest = OneTimeWorkRequestBuilder<EmergencyPollingWorker>()
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context).enqueue(workRequest)
            Log.d("EmergencyWorker", "Enqueued immediate emergency polling work.")
        }
    }
}
