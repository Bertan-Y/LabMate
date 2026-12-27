package com.labmate.app.ui.screens

import android.media.AudioManager
import android.media.ToneGenerator
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.labmate.app.logic.CommandParser
import com.labmate.app.ui.components.ListenForLocalVoiceCommand
import com.labmate.app.ui.theme.DarkBg
import com.labmate.app.ui.theme.DarkBg2
import com.labmate.app.ui.theme.DarkText
import com.labmate.app.ui.viewmodel.LabMateViewModel
import kotlinx.coroutines.delay

enum class TimerVoiceState {
    AWAITING_DURATION,
    AWAITING_CONFIRMATION,
    RUNNING
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimerScreen(
    viewModel: LabMateViewModel,
    onBack: () -> Unit
) {
    var voiceState by remember { mutableStateOf(TimerVoiceState.AWAITING_DURATION) }
    var currentDurationSeconds by remember { mutableIntStateOf(0) }
    
    // ToneGenerator for feedback
    val toneGen = remember { ToneGenerator(AudioManager.STREAM_ALARM, 100) }

    ListenForLocalVoiceCommand(viewModel) { intent ->
        when (intent) {
            is CommandParser.LocalVoiceIntent.SetDuration -> {
                if (voiceState == TimerVoiceState.AWAITING_DURATION) {
                    currentDurationSeconds = intent.totalSeconds
                    voiceState = TimerVoiceState.AWAITING_CONFIRMATION
                    toneGen.startTone(ToneGenerator.TONE_PROP_ACK, 200) // Feedback beep
                }
            }
            is CommandParser.LocalVoiceIntent.ConfirmStart -> {
                if (voiceState == TimerVoiceState.AWAITING_CONFIRMATION && currentDurationSeconds > 0) {
                    voiceState = TimerVoiceState.RUNNING
                    toneGen.startTone(ToneGenerator.TONE_PROP_BEEP2, 300)
                    viewModel.startTimer("Sesli Zamanlayıcı", currentDurationSeconds)
                    // Optional: auto-navigate back after starting
                }
            }
            else -> {}
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Zamanlayıcı Kurulumu", fontSize = 18.sp, color = DarkText) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Rounded.ArrowBackIosNew, contentDescription = "Geri", tint = DarkText)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = DarkBg2)
            )
        },
        containerColor = DarkBg
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Timer,
                contentDescription = null,
                modifier = Modifier.size(80.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(32.dp))

            when (voiceState) {
                TimerVoiceState.AWAITING_DURATION -> {
                    Text(
                        text = "Süreyi Söyleyin",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = DarkText
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "Örn: '5 dakika 30 saniye'",
                        fontSize = 16.sp,
                        color = Color.Gray
                    )
                }
                TimerVoiceState.AWAITING_CONFIRMATION -> {
                    val minutes = currentDurationSeconds / 60
                    val seconds = currentDurationSeconds % 60
                    val formattedTime = String.format("%02d:%02d", minutes, seconds)
                    
                    Text(
                        text = formattedTime,
                        fontSize = 48.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "Onaylamak için 'Başlat' deyin",
                        fontSize = 18.sp,
                        color = DarkText
                    )
                }
                TimerVoiceState.RUNNING -> {
                    Text(
                        text = "Zamanlayıcı Başladı!",
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "Sayaç arka planda çalışıyor.",
                        fontSize = 16.sp,
                        color = Color.Gray
                    )
                }
            }

            Spacer(modifier = Modifier.height(48.dp))

            // Mic indicator
            if (voiceState != TimerVoiceState.RUNNING) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Dinleniyor...",
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 14.sp
                    )
                }
            }
        }
    }
}
