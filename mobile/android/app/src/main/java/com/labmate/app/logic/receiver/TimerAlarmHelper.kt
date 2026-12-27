package com.labmate.app.logic.receiver

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.labmate.app.ui.activities.AlarmActivity

/**
 * Zamanlayıcı alarmları için tek merkezi zamanlama, iptal ve PendingIntent yardımcısı.
 * Her zamanlayıcı için yalnızca TEK bir AlarmManager kaydı oluşturur (çift çalmayı önler).
 */
object TimerAlarmHelper {

    fun timerAlarmRequestCode(timerId: String): Int = timerId.hashCode()

    private fun buildBroadcastIntent(
        context: Context,
        timerId: String,
        label: String,
        projectId: String? = null,
        experimentId: String? = null,
        procedureIndex: Int? = null,
        stepIndex: Int? = null
    ): Intent {
        return Intent(context, TimerReceiver::class.java).apply {
            putExtra("TIMER_LABEL", label)
            putExtra("TIMER_ID", timerId)
            putExtra("PROJECT_ID", projectId)
            putExtra("EXPERIMENT_ID", experimentId)
            if (procedureIndex != null) putExtra("PROCEDURE_INDEX", procedureIndex)
            if (stepIndex != null) putExtra("STEP_INDEX", stepIndex)
        }
    }

    private fun buildActivityIntent(
        context: Context,
        timerId: String,
        label: String,
        projectId: String? = null,
        experimentId: String? = null,
        procedureIndex: Int? = null,
        stepIndex: Int? = null
    ): Intent {
        return Intent(context, AlarmActivity::class.java).apply {
            putExtra("TIMER_LABEL", label)
            putExtra("TIMER_ID", timerId)
            putExtra("PROJECT_ID", projectId)
            putExtra("EXPERIMENT_ID", experimentId)
            if (procedureIndex != null) putExtra("PROCEDURE_INDEX", procedureIndex)
            if (stepIndex != null) putExtra("STEP_INDEX", stepIndex)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            )
        }
    }

    fun buildBroadcastPendingIntent(
        context: Context,
        timerId: String,
        label: String,
        projectId: String? = null,
        experimentId: String? = null,
        procedureIndex: Int? = null,
        stepIndex: Int? = null
    ): PendingIntent {
        val intent = buildBroadcastIntent(
            context, timerId, label, projectId, experimentId, procedureIndex, stepIndex
        )
        return PendingIntent.getBroadcast(
            context,
            timerAlarmRequestCode(timerId),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    fun buildActivityPendingIntent(
        context: Context,
        timerId: String,
        label: String,
        projectId: String? = null,
        experimentId: String? = null,
        procedureIndex: Int? = null,
        stepIndex: Int? = null
    ): PendingIntent {
        val intent = buildActivityIntent(
            context, timerId, label, projectId, experimentId, procedureIndex, stepIndex
        )
        return PendingIntent.getActivity(
            context,
            timerAlarmRequestCode(timerId),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    fun scheduleTimerAlarm(
        context: Context,
        timerId: String,
        label: String,
        triggerAtMillis: Long,
        projectId: String? = null,
        experimentId: String? = null,
        procedureIndex: Int? = null,
        stepIndex: Int? = null
    ) {
        cancelTimerAlarm(context, timerId)

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
        val broadcastPi = buildBroadcastPendingIntent(
            context, timerId, label, projectId, experimentId, procedureIndex, stepIndex
        )

        if (canExact) {
            try {
                // setAlarmClock + BroadcastReceiver (TimerReceiver): Doze'dan uyandırır ve arka plan FGS muafiyeti sağlar.
                val activityPi = buildActivityPendingIntent(
                    context, timerId, label, projectId, experimentId, procedureIndex, stepIndex
                )
                alarmManager.setAlarmClock(
                    AlarmManager.AlarmClockInfo(triggerAtMillis, activityPi),
                    broadcastPi
                )
            } catch (_: SecurityException) {
                try {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, broadcastPi)
                } catch (_: SecurityException) {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, broadcastPi)
                }
            }
        } else {
            // Exact alarm izni yoksa yalnızca broadcastPi ile setAndAllowWhileIdle kurulur.
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, broadcastPi)
        }
    }

    fun cancelTimerAlarm(context: Context, timerId: String) {
        if (timerId.isBlank()) return
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        val requestCode = timerAlarmRequestCode(timerId)
        val noCreateFlags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE

        val broadcastPi = PendingIntent.getBroadcast(
            context,
            requestCode,
            buildBroadcastIntent(context, timerId, ""),
            noCreateFlags
        )
        cancelPendingIntent(alarmManager, broadcastPi)

        val activityPi = PendingIntent.getActivity(
            context,
            requestCode,
            buildActivityIntent(context, timerId, ""),
            noCreateFlags
        )
        cancelPendingIntent(alarmManager, activityPi)
    }

    private fun cancelPendingIntent(alarmManager: AlarmManager?, pendingIntent: PendingIntent?) {
        if (pendingIntent == null) return
        try {
            alarmManager?.cancel(pendingIntent)
        } catch (_: Exception) {
        }
        try {
            pendingIntent.cancel()
        } catch (_: Exception) {
        }
    }
}
