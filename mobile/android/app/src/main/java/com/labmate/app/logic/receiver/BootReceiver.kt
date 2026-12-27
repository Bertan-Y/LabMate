package com.labmate.app.logic.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.labmate.app.logic.TimerStore

/**
 * Cihaz yeniden başladığında (ACTION_BOOT_COMPLETED) veya uygulama güncellendiğinde (ACTION_MY_PACKAGE_REPLACED),
 * aktif deney/kuluçka zamanlayıcılarını SharedPreferences'tan okuyup sistem AlarmManager'ına yeniden kaydeder.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        Log.d("BootReceiver", "Sistem yeniden başlatıldı veya paket güncellendi, zamanlayıcılar kurtarılıyor... ($action)")

        val activeTimers = TimerStore.loadTimers(context)
        val now = System.currentTimeMillis()

        for (timer in activeTimers) {
            if (timer.endTime > now && !TimerStore.isTimerHandled(context, timer.id)) {
                val remainingMs = timer.endTime - now
                Log.d("BootReceiver", "Kalan süre: ${remainingMs / 1000}s, Alarm yeniden kuruluyor: ${timer.label} (ID: ${timer.id})")
                TimerAlarmHelper.scheduleTimerAlarm(
                    context = context,
                    timerId = timer.id,
                    label = timer.label,
                    triggerAtMillis = timer.endTime,
                    projectId = timer.projectId,
                    experimentId = timer.experimentId,
                    procedureIndex = timer.procedureIndex,
                    stepIndex = timer.stepIndex
                )
            } else {
                TimerStore.removeTimer(context, timer.id)
            }
        }
    }
}
