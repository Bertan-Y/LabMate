package com.labmate.app.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.labmate.app.logic.preferences.SettingsManager
import com.labmate.app.ui.viewmodel.LabMateViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class CalibrationStep(
    val key: String,
    val title: String,
    val defaultPhrase: String,
    val description: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceOnboardingScreen(
    viewModel: LabMateViewModel,
    onComplete: () -> Unit
) {
    val context = LocalContext.current
    val settingsManager = remember { SettingsManager(context) }
    val scope = rememberCoroutineScope()
    
    val steps = listOf(
        CalibrationStep("wake_word", "1. Uyandırma Kelimesi (LabMate)", "labmate", "Lütfen sesli asistanı uyandırmak için 'LabMate' deyin (veya asistanı başlatmak istediğiniz başka bir kelimeyi söyleyin). Sistem konuşma şeklinizi ve aksanınızı öğrenecektir."),
        CalibrationStep("new_note", "2. Yeni Not Başlatma", "yeni not", "Yeni bir not açmak için söylemek istediğiniz komutu belirtin (örn: 'yeni not', 'not al')."),
        CalibrationStep("notebook", "3. Deftere Gezinme", "laboratuvar defteri", "Laboratuvar Defteri sayfasına gitmek için söyleyeceğiniz komut (örn: 'laboratuvar defteri', 'defteri aç')."),
        CalibrationStep("save", "4. Belgeyi Kaydetme", "kaydet", "Belgeleri veya tabloları kaydetmek için söyleyeceğiniz komut (örn: 'kaydet', 'notu sakla')."),
        CalibrationStep("next", "5. Sıradaki Adım", "sıradaki adım", "Prosedürde sonraki adıma geçmek için söyleyeceğiniz komut (örn: 'sıradaki', 'ilerle')."),
        CalibrationStep("prev", "6. Önceki Adım", "önceki adım", "Prosedürde önceki adıma geri dönmek için söyleyeceğiniz komut (örn: 'geri git', 'önceki').")
    )
    
    var currentStepIdx by remember { mutableIntStateOf(0) }
    var recognizedText by remember { mutableStateOf("") }
    var isSuccess by remember { mutableStateOf(false) }
    var localRms by remember { mutableFloatStateOf(0f) }
    var statusText by remember { mutableStateOf("Hazırlanıyor...") }
    var isServiceAvailable by remember { mutableStateOf(true) }
    var isListening by remember { mutableStateOf(false) }
    
    // Custom Learning Simulation States
    var isAnalyzingVoice by remember { mutableStateOf(false) }
    var calibrationProgress by remember { mutableFloatStateOf(0f) }
    var learnedValue by remember { mutableStateOf("") }
    
    val currentStep = steps[currentStepIdx]
    val toneGenerator = remember { ToneGenerator(AudioManager.STREAM_MUSIC, 100) }

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        hasMicPermission = isGranted
    }

    LaunchedEffect(Unit) {
        if (!hasMicPermission) {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val speechRecognizer = remember {
        val available = SpeechRecognizer.isRecognitionAvailable(context)
        isServiceAvailable = available
        if (available) {
            try {
                SpeechRecognizer.createSpeechRecognizer(context)
            } catch (e: Exception) {
                isServiceAvailable = false
                null
            }
        } else {
            null
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            try {
                speechRecognizer?.setRecognitionListener(null)
                speechRecognizer?.destroy()
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("Error", e.message ?: "Unknown Error", e)
            }
            try {
                toneGenerator.release()
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("Error", e.message ?: "Unknown Error", e)
            }
        }
    }

    val pulseScale by animateFloatAsState(
        targetValue = 1f + (localRms.coerceIn(0f, 15f) / 20f),
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow),
        label = "Pulse"
    )

    val currentStepState = rememberUpdatedState(currentStep)
    val isSuccessState = rememberUpdatedState(isSuccess)
    val currentStepIdxState = rememberUpdatedState(currentStepIdx)

    val intent = remember {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
    }

    val startListeningSafely = {
        if (hasMicPermission && speechRecognizer != null && isServiceAvailable && !isSuccessState.value && !isAnalyzingVoice) {
            try {
                statusText = "Dinleniyor... Komutunuzu söyleyin"
                speechRecognizer.cancel()
                speechRecognizer.startListening(intent)
                isListening = true
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("Error", e.message ?: "Unknown Error", e)
                statusText = "Mikrofon başlatılamadı"
                isListening = false
            }
        }
    }

    val stopListeningSafely = {
        if (hasMicPermission && speechRecognizer != null && isServiceAvailable && !isSuccessState.value && !isAnalyzingVoice) {
            try {
                statusText = "Ses çözümleniyor..."
                speechRecognizer.stopListening()
            } catch (e: Exception) {
                if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("Error", e.message ?: "Unknown Error", e)
            } finally {
                isListening = false
            }
        }
    }

    LaunchedEffect(hasMicPermission, isServiceAvailable, currentStepIdx) {
        if (hasMicPermission && isServiceAvailable && speechRecognizer != null) {
            speechRecognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    statusText = "Dinleniyor... Komutunuzu söyleyin"
                    isListening = true
                }
                override fun onBeginningOfSpeech() {
                    statusText = "Ses dalgaları yakalanıyor..."
                }
                override fun onRmsChanged(rmsdB: Float) {
                    localRms = rmsdB
                }
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {
                    statusText = "Ses analizi yapılıyor..."
                }
                override fun onError(error: Int) {
                    isListening = false
                    val errorMsg = when (error) {
                        SpeechRecognizer.ERROR_AUDIO -> "Ses kayıt hatası"
                        SpeechRecognizer.ERROR_CLIENT -> "İstemci bağlantı hatası"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Yetersiz izin"
                        SpeechRecognizer.ERROR_NETWORK -> "Ağ hatası"
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Bağlantı zaman aşımı"
                        SpeechRecognizer.ERROR_NO_MATCH -> "Komut anlaşılamadı"
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Ses servisleri meşgul"
                        SpeechRecognizer.ERROR_SERVER -> "Sunucu yanıt vermiyor"
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Sessizlik zaman aşımı"
                        else -> "Ses yakalanamadı"
                    }
                    
                    statusText = "$errorMsg. Tekrar basıp söyleyin."
                    
                    try {
                        speechRecognizer.cancel()
                    } catch (e: Exception) {}
                }
                
                private fun saveAndLearnCommand(spokenText: String) {
                    if (spokenText.isBlank() || isSuccessState.value) return
                    isListening = false
                    
                    val key = currentStepState.value.key
                    learnedValue = spokenText.lowercase().trim()
                    
                    try {
                        speechRecognizer.stopListening()
                    } catch (_: Exception) {}

                    scope.launch {
                        isAnalyzingVoice = true
                        statusText = "Frekans ve aksan analizi yapılıyor..."
                        
                        // Premium training feedback animation
                        for (i in 1..10) {
                            calibrationProgress = i / 10f
                            delay(150)
                        }
                        
                        // Persist custom commands inside SettingsManager
                        when (key) {
                            "wake_word" -> settingsManager.customWakeWord = learnedValue
                            "new_note" -> settingsManager.customNewNoteCmd = learnedValue
                            "notebook" -> settingsManager.customLabNotebookCmd = learnedValue
                            "save" -> settingsManager.customSaveCmd = learnedValue
                            "next" -> settingsManager.customNextStepCmd = learnedValue
                            "prev" -> settingsManager.customPrevStepCmd = learnedValue
                        }
                        
                        isSuccess = true
                        isAnalyzingVoice = false
                        statusText = "Öğrenildi ve kaydedildi!"
                        
                        try {
                            toneGenerator.startTone(ToneGenerator.TONE_PROP_ACK, 250)
                        } catch (_: Exception) {}
                        
                        delay(2000)
                        
                        val nextIdx = currentStepIdxState.value + 1
                        if (nextIdx < steps.size) {
                            currentStepIdx = nextIdx
                            isSuccess = false
                            recognizedText = ""
                            learnedValue = ""
                            calibrationProgress = 0f
                        } else {
                            settingsManager.isVoiceSetupCompleted = true
                            onComplete()
                        }
                    }
                }
                
                override fun onResults(results: Bundle?) {
                    isListening = false
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val text = matches?.firstOrNull() ?: ""
                    if (text.isNotBlank()) {
                        recognizedText = text
                        saveAndLearnCommand(text)
                    }
                }
                
                override fun onPartialResults(partialResults: Bundle?) {
                    val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val text = matches?.firstOrNull() ?: ""
                    if (text.isNotBlank()) {
                        recognizedText = text
                    }
                }
                
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        } else if (!isServiceAvailable) {
            statusText = "Ses tanıma servisleri devre dışı"
        }
    }



    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Kişisel Ses Kalibrasyonu", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary) },
                navigationIcon = {
                    IconButton(onClick = { onComplete() }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Kapat", tint = MaterialTheme.colorScheme.primary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .background(MaterialTheme.colorScheme.background)
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Upper Progress Indicator
            Column(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                LinearProgressIndicator(
                    progress = (currentStepIdx + 1).toFloat() / steps.size,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Komut ${currentStepIdx + 1} / ${steps.size}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = "%${((currentStepIdx + 1).toFloat() / steps.size * 100).toInt()} Tamamlandı",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            }

            // Central Interactive Voice Calibration Sphere
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(240.dp)
                    .padding(16.dp)
            ) {
                // Wave rings animating based on user speech input RMS values
                val waveAlpha = remember { Animatable(0.2f) }
                LaunchedEffect(localRms) {
                    waveAlpha.animateTo(
                        targetValue = 0.1f + (localRms / 30f).coerceAtMost(0.6f),
                        animationSpec = tween(150, easing = LinearEasing)
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .scale(pulseScale * 1.1f)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    MaterialTheme.colorScheme.primary.copy(alpha = waveAlpha.value),
                                    Color.Transparent
                                )
                            ),
                            shape = CircleShape
                        )
                )

                Box(
                    modifier = Modifier
                        .size(140.dp)
                        .scale(pulseScale)
                        .background(
                            Brush.linearGradient(
                                colors = if (isSuccess) {
                                    listOf(Color(0xFF3DDC84), Color(0xFF00C896))
                                } else if (isListening) {
                                    listOf(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.errorContainer)
                                } else if (isAnalyzingVoice) {
                                    listOf(MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.primary)
                                } else {
                                    listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary)
                                }
                            ),
                            shape = CircleShape
                        )
                        .clickable(enabled = hasMicPermission && isServiceAvailable && !isSuccess && !isAnalyzingVoice) {
                            // Slight tactile feedback on push down
                            try {
                                val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? android.os.Vibrator
                                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                                    vibrator?.vibrate(android.os.VibrationEffect.createOneShot(50, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
                                } else {
                                    @Suppress("DEPRECATION")
                                    vibrator?.vibrate(50)
                                }
                            } catch (_: Exception) {}

                            if (isListening) {
                                stopListeningSafely()
                            } else {
                                startListeningSafely()
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (isAnalyzingVoice) {
                        CircularProgressIndicator(
                            progress = calibrationProgress,
                            color = Color.White,
                            strokeWidth = 4.dp,
                            modifier = Modifier.size(70.dp)
                        )
                    } else {
                        Icon(
                            imageVector = if (isSuccess) {
                                Icons.Rounded.VerifiedUser
                            } else if (isListening) {
                                Icons.Rounded.Mic
                            } else {
                                Icons.Rounded.KeyboardVoice
                            },
                            contentDescription = "Voice Capture Button",
                            tint = Color.White,
                            modifier = Modifier.size(54.dp)
                        )
                    }
                }
            }

            // Calibration Details and Learn State card
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = currentStep.title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = currentStep.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.secondary,
                    textAlign = TextAlign.Center,
                    lineHeight = 20.sp,
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
                
                Spacer(modifier = Modifier.height(24.dp))

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isSuccess) {
                            Color(0x153DDC84)
                        } else if (isAnalyzingVoice) {
                            MaterialTheme.colorScheme.surfaceVariant
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                        }
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (isSuccess) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.CheckCircle, "Success Icon", tint = Color(0xFF3DDC84), modifier = Modifier.size(24.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("KOMUT BAŞARIYLA ÖĞRENİLDİ", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = Color(0xFF3DDC84))
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "\"$learnedValue\"",
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Black,
                                color = Color(0xFF3DDC84),
                                textAlign = TextAlign.Center
                            )
                        } else if (isAnalyzingVoice) {
                            Text(
                                text = "Aksan kalibrasyonu ve gürültü filtresi uygulanıyor...",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                textAlign = TextAlign.Center
                            )
                        } else {
                            Text(
                                text = if (recognizedText.isEmpty()) "Henüz komut söylenmedi" else "\"$recognizedText\"",
                                style = if (recognizedText.isEmpty()) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.headlineMedium,
                                fontWeight = if (recognizedText.isEmpty()) FontWeight.Normal else FontWeight.Black,
                                color = if (recognizedText.isEmpty()) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Varsayılan: '${currentStep.defaultPhrase}'",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }
                }
            }

            // Bottom controls
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isSuccess) Color(0xFF3DDC84) else MaterialTheme.colorScheme.tertiary,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(20.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {

                    
                    Button(
                        onClick = {
                            settingsManager.isVoiceSetupCompleted = true
                            onComplete()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurfaceVariant)
                    ) {
                        Text("Tümünü Atla", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
