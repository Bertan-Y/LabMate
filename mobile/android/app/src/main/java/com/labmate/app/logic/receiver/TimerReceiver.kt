package com.labmate.app.logic.receiver

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.labmate.app.logic.TimerStore
import com.labmate.app.ui.viewmodel.ActiveTimer
import java.util.UUID

class TimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        val timerId = intent.getStringExtra("TIMER_ID") ?: ""
        val rawLabel = intent.getStringExtra("TIMER_LABEL")?.trim().orEmpty()
        val timerLabel = if (rawLabel.isBlank() ||
            rawLabel.equals("Hızlı Zamanlayıcı", ignoreCase = true) ||
            rawLabel.equals("Zamanlayıcı", ignoreCase = true)
        ) {
            "Zamanlayıcı"
        } else {
            rawLabel
        }
        val projectId = intent.getStringExtra("PROJECT_ID")
        val experimentId = intent.getStringExtra("EXPERIMENT_ID")
        val procedureIndex = if (intent.hasExtra("PROCEDURE_INDEX")) intent.getIntExtra("PROCEDURE_INDEX", -1) else null
        val stepIndex = if (intent.hasExtra("STEP_INDEX")) intent.getIntExtra("STEP_INDEX", -1) else null

        if (action == ACTION_SNOOZE_5M) {
            if (timerId.isNotBlank()) {
                cleanupHandledTimer(context, timerId)
            }
            AlarmService.stopAlarm(context, timerId)

            val snoozeSecs = 5 * 60
            val endTime = System.currentTimeMillis() + (snoozeSecs * 1000L)
            val newTimerId = "${System.currentTimeMillis()}-${UUID.randomUUID().toString().take(6)}"
            val newTimer = ActiveTimer(
                id = newTimerId,
                label = if (rawLabel.isBlank()) "" else "$timerLabel (+5 dk)",
                totalSeconds = snoozeSecs,
                remainingSeconds = snoozeSecs,
                endTime = endTime,
                projectId = projectId,
                experimentId = experimentId,
                procedureIndex = procedureIndex,
                stepIndex = stepIndex
            )
            TimerStore.clearTimerHandled(context, newTimerId)
            TimerStore.addOrUpdateTimer(context, newTimer)
            TimerAlarmHelper.scheduleTimerAlarm(
                context = context,
                timerId = newTimer.id,
                label = newTimer.label,
                triggerAtMillis = endTime,
                projectId = projectId,
                experimentId = experimentId,
                procedureIndex = procedureIndex,
                stepIndex = stepIndex
            )

            cancelAlarmNotifications(context, timerId)
            return
        }

        if (action == ACTION_DISMISS) {
            if (timerId.isNotBlank()) {
                cleanupHandledTimer(context, timerId)
            }
            AlarmService.stopAlarm(context, timerId)
            cancelAlarmNotifications(context, timerId)
            return
        }

        if (timerId.isNotBlank()) {
            if (TimerStore.isTimerHandled(context, timerId)) {
                return
            }
            cleanupHandledTimer(context, timerId)
        }

        // Kesintisiz alarm + sesli uyarı + tam ekran AlarmActivity başlatan ön plan servisini tetikle
        AlarmService.startAlarm(
            context = context,
            timerId = timerId.ifBlank { "default_timer" },
            timerLabel = timerLabel,
            projectId = projectId,
            experimentId = experimentId,
            procedureIndex = procedureIndex,
            stepIndex = stepIndex
        )
    }

    private fun cleanupHandledTimer(context: Context, timerId: String) {
        TimerStore.markTimerHandled(context, timerId)
        TimerStore.removeTimer(context, timerId)
        TimerAlarmHelper.cancelTimerAlarm(context, timerId)
    }

    private fun cancelAlarmNotifications(context: Context, timerId: String) {
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        notificationManager.cancel(timerId.hashCode())
        notificationManager.cancel(AlarmService.NOTIFICATION_ID)
    }

    companion object {
        const val ACTION_SNOOZE_5M = "com.labmate.app.ACTION_TIMER_SNOOZE_5M"
        const val ACTION_DISMISS = "com.labmate.app.ACTION_TIMER_DISMISS"
    }
}
