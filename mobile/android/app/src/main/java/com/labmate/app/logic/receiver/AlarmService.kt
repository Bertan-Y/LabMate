package com.labmate.app.logic.receiver

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import com.labmate.app.MainActivity
import com.labmate.app.assistant.TextToSpeechManager
import com.labmate.app.logic.TimerStore
import com.labmate.app.ui.activities.AlarmActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class RingingAlarmState(
    val timerId: String,
    val label: String,
    val projectId: String? = null,
    val experimentId: String? = null,
    val procedureIndex: Int? = null,
    val stepIndex: Int? = null
)

/**
 * Zamanlayıcı süresi dolduğunda ekran kapalı, kilitli veya başka bir uygulamada olunsa bile:
 * 1. Kesintisiz alarm zil sesi + uyarı tonu (`USAGE_ALARM` / `STREAM_ALARM`),
 * 2. Kesintisiz titreşim (`VibrationEffect.createWaveform(..., 0)`),
 * 3. Türkçe sesli uyarı (`TextToSpeechManager` ile "[Timer Adı] süresi bitti"),
 * 4. Tam ekran `AlarmActivity` başlatma
 * işlemlerini kullanıcı "Durdur / Kapat" diyene kadar sürdüren Foreground Service.
 */
class AlarmService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var mediaPlayer: MediaPlayer? = null
    private var toneGenerator: ToneGenerator? = null
    private var vibrator: Vibrator? = null
    private var ttsManager: TextToSpeechManager? = null
    private var loopJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var currentTimerId: String = ""
    private var isPlayingAlarm: Boolean = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isServiceActive = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val action = intent.action
        if (action == ACTION_STOP_ALARM) {
            val targetId = intent.getStringExtra("TIMER_ID")
            if (targetId.isNullOrBlank() || targetId == currentTimerId || !isPlayingAlarm) {
                stopAlarmAndSelf()
            }
            return START_NOT_STICKY
        }

        val timerId = intent.getStringExtra("TIMER_ID") ?: "default_timer"
        if (isPlayingAlarm && currentTimerId == timerId) {
            isServiceActive = true
            return START_NOT_STICKY
        }
        if (isPlayingAlarm && currentTimerId != timerId) {
            cleanupMediaAndVibration()
        }
        isPlayingAlarm = true
        isServiceActive = true
        val rawLabel = intent.getStringExtra("TIMER_LABEL")?.trim().orEmpty()
        val displayLabel = if (rawLabel.isBlank() ||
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

        currentTimerId = timerId
        _ringingAlarm.value = RingingAlarmState(
            timerId = timerId,
            label = displayLabel,
            projectId = projectId,
            experimentId = experimentId,
            procedureIndex = procedureIndex,
            stepIndex = stepIndex
        )
        com.labmate.app.widget.WidgetUpdater.updateWidgets(this)

        // Önceki çalan ses/titreşim varsa temizle
        cleanupMediaAndVibration()

        // WakeLock al (cihaz uyku moduna geçip sesi kesmesin ve ekranı uyandırsın)
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            @Suppress("DEPRECATION")
            wakeLock = pm?.newWakeLock(
                PowerManager.FULL_WAKE_LOCK or
                    PowerManager.ACQUIRE_CAUSES_WAKEUP or
                    PowerManager.ON_AFTER_RELEASE,
                "LabMate:AlarmWakeLock"
            )?.apply {
                acquire(10 * 60 * 1000L) // Maksimum 10 dakika
            }
        } catch (_: Exception) {
        }

        val notification = buildAlarmNotification(
            timerId = timerId,
            timerLabel = displayLabel,
            projectId = projectId,
            experimentId = experimentId,
            procedureIndex = procedureIndex,
            stepIndex = stepIndex
        )

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: Exception) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val fallbackNotification = createAlarmNotification(
                context = this,
                timerId = timerId,
                timerLabel = displayLabel,
                projectId = projectId,
                experimentId = experimentId,
                procedureIndex = procedureIndex,
                stepIndex = stepIndex,
                withAlarmSoundAndVibration = true
            )
            nm.notify(NOTIFICATION_ID, fallbackNotification)
        }

        // Tam ekran AlarmActivity'yi doğrudan başlatmayı dene
        try {
            val alarmIntent = Intent(this, AlarmActivity::class.java).apply {
                putExtra("TIMER_LABEL", displayLabel)
                putExtra("TIMER_ID", timerId)
                putExtra("PROJECT_ID", projectId)
                putExtra("EXPERIMENT_ID", experimentId)
                if (procedureIndex != null) putExtra("PROCEDURE_INDEX", procedureIndex)
                if (stepIndex != null) putExtra("STEP_INDEX", stepIndex)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                        Intent.FLAG_ACTIVITY_NO_USER_ACTION
                )
            }
            startActivity(alarmIntent)
        } catch (_: Exception) {
        }

        startContinuousAlarm(displayLabel)

        return START_NOT_STICKY
    }

    private fun startContinuousAlarm(displayLabel: String) {
        // 1. Alarm ses seviyesini kontrol et; eğer 0 ise en az %70'e çıkar ki ses açıkken mutlaka duyulsun
        try {
            val audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (audioManager != null) {
                val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
                val curVol = audioManager.getStreamVolume(AudioManager.STREAM_ALARM)
                if (curVol == 0 && maxVol > 0) {
                    audioManager.setStreamVolume(
                        AudioManager.STREAM_ALARM,
                        (maxVol * 0.75).toInt().coerceAtLeast(1),
                        0
                    )
                }
            }
        } catch (_: Exception) {
        }

        // 2. Sistem alarm zil sesini loop olarak başlat
        try {
            val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            if (alarmUri != null) {
                mediaPlayer = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    setDataSource(this@AlarmService, alarmUri)
                    isLooping = true
                    prepare()
                    start()
                }
            }
        } catch (_: Exception) {
        }

        // 3. Yedek kesintisiz alarm tonu + Sesli (TTS) okuma döngüsü
        try {
            toneGenerator = ToneGenerator(AudioManager.STREAM_ALARM, 100)
        } catch (_: Exception) {
        }

        try {
            ttsManager = TextToSpeechManager(this)
        } catch (_: Exception) {
        }

        val konusmaMetni = if (displayLabel.equals("Zamanlayıcı", ignoreCase = true)) {
            "Zamanlayıcı süresi bitti! Lütfen kontrol edin."
        } else {
            "$displayLabel zamanlayıcısının süresi bitti! Lütfen kontrol edin."
        }

        loopJob = serviceScope.launch {
            var tick = 0
            while (isActive) {
                try {
                    toneGenerator?.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 350)
                } catch (_: Exception) {
                }
                if (tick % 6 == 1) { // Her ~4.5 saniyede bir sesli olarak timer'ın bittiğini söyle
                    try {
                        ttsManager?.speak(konusmaMetni, flush = false)
                    } catch (_: Exception) {
                    }
                }
                tick++
                delay(750)
            }
        }

        // 4. Kesintisiz güçlü titreşim (repeat = 0 -> kapatılana kadar sonsuz döngü)
        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val vibAttrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                vibrator?.vibrate(
                    VibrationEffect.createWaveform(longArrayOf(0, 700, 400, 700, 400), 0),
                    vibAttrs
                )
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(longArrayOf(0, 700, 400, 700, 400), 0)
            }
        } catch (_: Exception) {
        }
    }

    private fun buildAlarmNotification(
        timerId: String,
        timerLabel: String,
        projectId: String?,
        experimentId: String?,
        procedureIndex: Int?,
        stepIndex: Int?
    ): Notification {
        return createAlarmNotification(
            context = this,
            timerId = timerId,
            timerLabel = timerLabel,
            projectId = projectId,
            experimentId = experimentId,
            procedureIndex = procedureIndex,
            stepIndex = stepIndex,
            withAlarmSoundAndVibration = false
        )
    }

    private fun cleanupMediaAndVibration() {
        loopJob?.cancel()
        loopJob = null

        try {
            ttsManager?.stop()
            ttsManager?.destroy()
        } catch (_: Exception) {
        }
        ttsManager = null

        try {
            toneGenerator?.stopTone()
            toneGenerator?.release()
        } catch (_: Exception) {
        }
        toneGenerator = null

        try {
            if (mediaPlayer?.isPlaying == true) {
                mediaPlayer?.stop()
            }
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null

        try {
            vibrator?.cancel()
        } catch (_: Exception) {
        }
        vibrator = null

        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: Exception) {
        }
        wakeLock = null
    }

    private fun stopAlarmAndSelf() {
        val stoppedId = currentTimerId
        isPlayingAlarm = false
        isServiceActive = false
        currentTimerId = ""
        _ringingAlarm.value = null
        cleanupMediaAndVibration()
        if (stoppedId.isNotBlank()) {
            TimerStore.markTimerHandled(this, stoppedId)
            TimerStore.removeTimer(this, stoppedId)
            TimerAlarmHelper.cancelTimerAlarm(this, stoppedId)
        }
        com.labmate.app.widget.WidgetUpdater.updateWidgets(this)
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(NOTIFICATION_ID)
        if (stoppedId.isNotBlank()) {
            nm.cancel(stoppedId.hashCode())
        }
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
        stopSelf()
    }

    override fun onDestroy() {
        isPlayingAlarm = false
        isServiceActive = false
        currentTimerId = ""
        _ringingAlarm.value = null
        cleanupMediaAndVibration()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_ALARM = "com.labmate.app.ACTION_START_ALARM"
        const val ACTION_STOP_ALARM = "com.labmate.app.ACTION_STOP_ALARM"
        const val NOTIFICATION_ID = 991100
        private const val CHANNEL_ID = "timer_continuous_alarm_channel_v3"
        private const val FALLBACK_CHANNEL_ID = "timer_fallback_alarm_channel_v1"

        @Volatile
        private var isServiceActive: Boolean = false

        private val _ringingAlarm = MutableStateFlow<RingingAlarmState?>(null)
        val ringingAlarm: StateFlow<RingingAlarmState?> = _ringingAlarm.asStateFlow()

        private fun createAlarmNotification(
            context: Context,
            timerId: String,
            timerLabel: String,
            projectId: String?,
            experimentId: String?,
            procedureIndex: Int?,
            stepIndex: Int?,
            withAlarmSoundAndVibration: Boolean
        ): Notification {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channelId = if (withAlarmSoundAndVibration) FALLBACK_CHANNEL_ID else CHANNEL_ID

            val channel = if (withAlarmSoundAndVibration) {
                val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                val audioAttrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                NotificationChannel(
                    channelId,
                    "LabMate Yedek Alarmlar",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Ön plan servisi başlatılamadığında devreye giren alarm bildirimi"
                    enableLights(true)
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0, 700, 400, 700, 400)
                    setSound(alarmUri, audioAttrs)
                    setBypassDnd(true)
                    lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
                }
            } else {
                // Bildirim kanalında ekstra ses/titreşim kapalı tutulur çünkü sesi ve titreşimi
                // doğrudan AlarmService kesintisiz olarak yönetir (çakışmayı ve 2 kez titreyip susmayı önler).
                NotificationChannel(
                    channelId,
                    "LabMate Kesintisiz Alarmlar",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Süresi dolan zamanlayıcılar için tam ekran kesintisiz alarm"
                    enableLights(true)
                    enableVibration(false)
                    setSound(null, null)
                    setBypassDnd(true)
                    lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
                }
            }
            nm.createNotificationChannel(channel)

            val alarmIntent = Intent(context, AlarmActivity::class.java).apply {
                putExtra("TIMER_LABEL", timerLabel)
                putExtra("TIMER_ID", timerId)
                putExtra("PROJECT_ID", projectId)
                putExtra("EXPERIMENT_ID", experimentId)
                if (procedureIndex != null) putExtra("PROCEDURE_INDEX", procedureIndex)
                if (stepIndex != null) putExtra("STEP_INDEX", stepIndex)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_NO_USER_ACTION
            }
            val fullScreenPendingIntent = PendingIntent.getActivity(
                context,
                timerId.hashCode(),
                alarmIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val snoozeIntent = Intent(context, TimerReceiver::class.java).apply {
                action = TimerReceiver.ACTION_SNOOZE_5M
                putExtra("TIMER_ID", timerId)
                putExtra("TIMER_LABEL", timerLabel)
                putExtra("PROJECT_ID", projectId)
                putExtra("EXPERIMENT_ID", experimentId)
                if (procedureIndex != null) putExtra("PROCEDURE_INDEX", procedureIndex)
                if (stepIndex != null) putExtra("STEP_INDEX", stepIndex)
            }
            val snoozePendingIntent = PendingIntent.getBroadcast(
                context,
                (timerId + "_snooze").hashCode(),
                snoozeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val dismissIntent = Intent(context, TimerReceiver::class.java).apply {
                action = TimerReceiver.ACTION_DISMISS
                putExtra("TIMER_ID", timerId)
            }
            val dismissPendingIntent = PendingIntent.getBroadcast(
                context,
                (timerId + "_dismiss").hashCode(),
                dismissIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val builder = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle("🚨 SÜRE DOLDU: ${timerLabel.uppercase()}")
                .setContentText("Alarm çalıyor — Durdurmak için dokunun.")
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setOngoing(true)
                .setAutoCancel(false)
                .setFullScreenIntent(fullScreenPendingIntent, true)
                .setContentIntent(fullScreenPendingIntent)
                .addAction(android.R.drawable.ic_popup_sync, "+5 Dk Ertele", snoozePendingIntent)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Alarmı Kapat", dismissPendingIntent)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

            if (!projectId.isNullOrBlank()) {
                val openIntent = Intent(context, MainActivity::class.java).apply {
                    putExtra("NAV_PROJECT_ID", projectId)
                    putExtra("NAV_EXPERIMENT_ID", experimentId)
                    if (procedureIndex != null) putExtra("NAV_PROCEDURE_INDEX", procedureIndex)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                val contentPendingIntent = PendingIntent.getActivity(
                    context,
                    (timerId + "_open").hashCode(),
                    openIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.addAction(android.R.drawable.ic_media_play, "Deneye Git", contentPendingIntent)
            }

            return builder.build()
        }

        fun startAlarm(
            context: Context,
            timerId: String,
            timerLabel: String,
            projectId: String? = null,
            experimentId: String? = null,
            procedureIndex: Int? = null,
            stepIndex: Int? = null
        ) {
            val cleanLabel = if (timerLabel.isBlank() ||
                timerLabel.equals("Hızlı Zamanlayıcı", ignoreCase = true) ||
                timerLabel.equals("Zamanlayıcı", ignoreCase = true)
            ) {
                "Zamanlayıcı"
            } else {
                timerLabel.trim()
            }
            _ringingAlarm.value = RingingAlarmState(
                timerId = timerId,
                label = cleanLabel,
                projectId = projectId,
                experimentId = experimentId,
                procedureIndex = procedureIndex,
                stepIndex = stepIndex
            )
            val serviceIntent = Intent(context, AlarmService::class.java).apply {
                action = ACTION_START_ALARM
                putExtra("TIMER_ID", timerId)
                putExtra("TIMER_LABEL", cleanLabel)
                putExtra("PROJECT_ID", projectId)
                putExtra("EXPERIMENT_ID", experimentId)
                if (procedureIndex != null) putExtra("PROCEDURE_INDEX", procedureIndex)
                if (stepIndex != null) putExtra("STEP_INDEX", stepIndex)
            }
            var started = false
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(serviceIntent)
                } else {
                    context.startService(serviceIntent)
                }
                started = true
            } catch (_: Exception) {
                try {
                    context.startService(serviceIntent)
                    started = true
                } catch (_: Exception) {
                    started = false
                }
            }
            if (!started) {
                try {
                    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    val fallbackNotification = createAlarmNotification(
                        context = context,
                        timerId = timerId,
                        timerLabel = cleanLabel,
                        projectId = projectId,
                        experimentId = experimentId,
                        procedureIndex = procedureIndex,
                        stepIndex = stepIndex,
                        withAlarmSoundAndVibration = true
                    )
                    nm.notify(NOTIFICATION_ID, fallbackNotification)
                } catch (_: Exception) {
                }
            }
        }

        fun stopAlarm(context: Context, timerId: String? = null) {
            val targetId = timerId?.takeIf { it.isNotBlank() }
            if (targetId != null) {
                TimerStore.markTimerHandled(context, targetId)
                TimerStore.removeTimer(context, targetId)
                TimerAlarmHelper.cancelTimerAlarm(context, targetId)
            }
            val shouldStopActiveAlarm =
                targetId == null || _ringingAlarm.value == null || _ringingAlarm.value?.timerId == targetId
            try {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                if (targetId != null) {
                    nm?.cancel(targetId.hashCode())
                }
                if (shouldStopActiveAlarm) {
                    nm?.cancel(NOTIFICATION_ID)
                }
            } catch (_: Exception) {
            }
            if (shouldStopActiveAlarm) {
                _ringingAlarm.value = null
            }
            com.labmate.app.widget.WidgetUpdater.updateWidgets(context)
            if (shouldStopActiveAlarm && isServiceActive) {
                try {
                    val stopIntent = Intent(context, AlarmService::class.java).apply {
                        action = ACTION_STOP_ALARM
                        if (targetId != null) {
                            putExtra("TIMER_ID", targetId)
                        }
                    }
                    context.startService(stopIntent)
                } catch (_: Exception) {
                    try {
                        context.stopService(Intent(context, AlarmService::class.java))
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }
}
