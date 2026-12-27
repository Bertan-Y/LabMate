package com.labmate.app.ui.activities

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.labmate.app.logic.VoiceAssistantManager
import com.labmate.app.logic.VoiceState
import com.labmate.app.logic.CommandParser
import com.labmate.app.logic.gesture.ElHareketi
import com.labmate.app.logic.gesture.ElHareketiYoneticisi
import com.labmate.app.ui.theme.LabMateTheme
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class AlarmActivity : ComponentActivity() {
    private data class AlarmUiPayload(
        val timerId: String,
        val rawLabel: String,
        val timerLabel: String,
        val projectId: String?,
        val experimentId: String?,
        val procedureIndex: Int?,
        val stepIndex: Int?
    )

    private var gestureManager: ElHareketiYoneticisi? = null
    private var isAlarmActive = true
    private var currentTimerId: String = ""
    private var sawRingingAlarmForCurrentTimer = false
    private var alarmOpenedAtElapsedMs: Long = 0L
    private var alarmPayloadState by mutableStateOf<AlarmUiPayload?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Wake up device and show over lock screen
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val payload = parseIntentPayload(intent)
        if (isStaleDuplicateTimer(payload.timerId)) {
            finish()
            return
        }
        activateAlarmForPayload(payload)

        // Bildirimden "Alarmı Kapat" vb. harici durdurmalarda aktiviteyi temiz şekilde kapat
        lifecycleScope.launch {
            com.labmate.app.logic.receiver.AlarmService.ringingAlarm.collect { ringing ->
                if (ringing != null && ringing.timerId == currentTimerId) {
                    sawRingingAlarmForCurrentTimer = true
                } else if (ringing == null && sawRingingAlarmForCurrentTimer && isAlarmActive) {
                    isAlarmActive = false
                    stopGestureManager()
                    VoiceAssistantManager.setState(VoiceState.SLEEPING)
                    finish()
                }
            }
        }

        // Sesli asistan "durdur" komutu dinleme
        lifecycleScope.launch {
            VoiceAssistantManager.globalVoiceEvents.collectLatest { intent ->
                if (intent is CommandParser.GlobalVoiceIntent.StopAlarm) {
                    stopAlarmAndFinish()
                }
            }
        }

        // Kamera izni varsa temassız el hareketi ile susturmayı başlat
        val hasCameraPermission = ContextCompat.checkSelfPermission(
            this,
            android.Manifest.permission.CAMERA
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED

        if (hasCameraPermission) {
            try {
                gestureManager = ElHareketiYoneticisi(this, lifecycleScope).apply {
                    baslat(this@AlarmActivity)
                }
                lifecycleScope.launch {
                    gestureManager?.hareketAkisi?.collectLatest { hareket ->
                        // İlk 2500ms boyunca kamera otomatik pozlama / açılış titremesinin alarmı hemen susturmasını engelle
                        if (hareket != ElHareketi.YOK &&
                            android.os.SystemClock.elapsedRealtime() - alarmOpenedAtElapsedMs >= 2500L
                        ) {
                            stopAlarmAndFinish()
                        }
                    }
                }
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("AlarmActivity", "El hareketi başlatılamadı: ${e.message}")
            }
        }

        setContent {
            LabMateTheme {
                val activePayload = alarmPayloadState ?: payload
                AlarmScreen(
                    label = activePayload.timerLabel.uppercase(),
                    isHandGestureActive = hasCameraPermission,
                    onDismiss = { stopAlarmAndFinish() },
                    onSnooze5Min = {
                        snooze5MinAndFinish(
                            timerId = activePayload.timerId,
                            rawLabel = activePayload.rawLabel,
                            timerLabel = activePayload.timerLabel,
                            projectId = activePayload.projectId,
                            experimentId = activePayload.experimentId,
                            procedureIndex = activePayload.procedureIndex,
                            stepIndex = activePayload.stepIndex
                        )
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (isFinishing || isDestroyed) {
            startActivity(Intent(this, AlarmActivity::class.java).apply {
                putExtras(intent)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            return
        }
        setIntent(intent)
        val payload = parseIntentPayload(intent)
        if (isStaleDuplicateTimer(payload.timerId)) {
            if (!isAlarmActive) finish()
            return
        }
        activateAlarmForPayload(payload)
    }

    private fun parseIntentPayload(intent: Intent): AlarmUiPayload {
        val rawLabel = intent.getStringExtra("TIMER_LABEL")?.trim().orEmpty()
        val timerLabel = if (rawLabel.isBlank() ||
            rawLabel.equals("Hızlı Zamanlayıcı", ignoreCase = true) ||
            rawLabel.equals("Zamanlayıcı", ignoreCase = true)
        ) {
            "Zamanlayıcı"
        } else {
            rawLabel
        }
        val timerId = intent.getStringExtra("TIMER_ID") ?: "default_timer"
        val projectId = intent.getStringExtra("PROJECT_ID")
        val experimentId = intent.getStringExtra("EXPERIMENT_ID")
        val procedureIndex = if (intent.hasExtra("PROCEDURE_INDEX")) intent.getIntExtra("PROCEDURE_INDEX", -1) else null
        val stepIndex = if (intent.hasExtra("STEP_INDEX")) intent.getIntExtra("STEP_INDEX", -1) else null
        return AlarmUiPayload(
            timerId = timerId,
            rawLabel = rawLabel,
            timerLabel = timerLabel,
            projectId = projectId,
            experimentId = experimentId,
            procedureIndex = procedureIndex,
            stepIndex = stepIndex
        )
    }

    private fun isStaleDuplicateTimer(timerId: String): Boolean {
        return timerId.isNotBlank() &&
            timerId != "default_timer" &&
            com.labmate.app.logic.TimerStore.isTimerHandled(this, timerId) &&
            com.labmate.app.logic.receiver.AlarmService.ringingAlarm.value?.timerId != timerId
    }

    private fun activateAlarmForPayload(payload: AlarmUiPayload) {
        currentTimerId = payload.timerId
        isAlarmActive = true
        sawRingingAlarmForCurrentTimer = false
        alarmOpenedAtElapsedMs = android.os.SystemClock.elapsedRealtime()
        alarmPayloadState = payload

        if (payload.timerId.isNotBlank() && payload.timerId != "default_timer") {
            com.labmate.app.logic.TimerStore.markTimerHandled(this, payload.timerId)
            com.labmate.app.logic.TimerStore.removeTimer(this, payload.timerId)
            com.labmate.app.logic.receiver.TimerAlarmHelper.cancelTimerAlarm(this, payload.timerId)
        }

        // Eğer AlarmService henüz çalışmıyorsa başlat (hem sesi hem titreşimi hem TTS'i kesintisiz o yönetir)
        com.labmate.app.logic.receiver.AlarmService.startAlarm(
            context = this,
            timerId = payload.timerId,
            timerLabel = payload.timerLabel,
            projectId = payload.projectId,
            experimentId = payload.experimentId,
            procedureIndex = payload.procedureIndex,
            stepIndex = payload.stepIndex
        )
        if (com.labmate.app.logic.receiver.AlarmService.ringingAlarm.value?.timerId == payload.timerId) {
            sawRingingAlarmForCurrentTimer = true
        }

        VoiceAssistantManager.setState(VoiceState.RINGING)
    }

    private fun snooze5MinAndFinish(
        timerId: String,
        rawLabel: String,
        timerLabel: String,
        projectId: String?,
        experimentId: String?,
        procedureIndex: Int?,
        stepIndex: Int?
    ) {
        val snoozeIntent = android.content.Intent(this, com.labmate.app.logic.receiver.TimerReceiver::class.java).apply {
            action = com.labmate.app.logic.receiver.TimerReceiver.ACTION_SNOOZE_5M
            putExtra("TIMER_ID", timerId)
            putExtra("TIMER_LABEL", if (rawLabel.isBlank()) "" else timerLabel)
            putExtra("PROJECT_ID", projectId)
            putExtra("EXPERIMENT_ID", experimentId)
            if (procedureIndex != null) putExtra("PROCEDURE_INDEX", procedureIndex)
            if (stepIndex != null) putExtra("STEP_INDEX", stepIndex)
        }
        sendBroadcast(snoozeIntent)
        stopAlarmAndFinish()
    }

    private fun stopGestureManager() {
        try {
            gestureManager?.durdur()
        } catch (_: Exception) {}
        gestureManager = null
    }

    private fun stopAlarmAndFinish() {
        if (!isAlarmActive) return
        isAlarmActive = false

        stopGestureManager()

        com.labmate.app.logic.receiver.AlarmService.stopAlarm(
            this,
            currentTimerId.takeIf { it.isNotBlank() }
        )
        VoiceAssistantManager.setState(VoiceState.SLEEPING)
        finish()
    }

    override fun onDestroy() {
        stopGestureManager()
        super.onDestroy()
    }
}

@Composable
fun AlarmScreen(
    label: String,
    isHandGestureActive: Boolean = false,
    onDismiss: () -> Unit,
    onSnooze5Min: (() -> Unit)? = null
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.errorContainer),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(24.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(120.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Rounded.Alarm,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.onError
                    )
                }
            }
            
            Spacer(modifier = Modifier.height(28.dp))
            
            Text(
                text = if (label.isBlank() || label == "ZAMANLAYICI") "SÜRE BİTTİ!" else "$label SÜRESİ BİTTİ!",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
                fontWeight = FontWeight.Black
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Zamanlayıcı tamamlandı, lütfen deneyi kontrol edin.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onErrorContainer,
                textAlign = TextAlign.Center,
                fontWeight = FontWeight.Medium
            )
            
            Spacer(modifier = Modifier.height(36.dp))
            
            // Büyük "ALARMI KAPAT" Butonu
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(72.dp)
            ) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = "Alarmı Kapat",
                    modifier = Modifier.size(32.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "ALARMI KAPAT",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Black
                )
            }

            if (onSnooze5Min != null) {
                Spacer(modifier = Modifier.height(14.dp))
                OutlinedButton(
                    onClick = onSnooze5Min,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    Text(
                        text = "+5 Dakika Ertele",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (isHandGestureActive) {
                Spacer(modifier = Modifier.height(20.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.15f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Rounded.PanTool,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Kameraya el sallayarak da durdurabilirsiniz",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}
