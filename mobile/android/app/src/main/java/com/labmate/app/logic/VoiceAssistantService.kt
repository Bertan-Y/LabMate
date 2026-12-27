package com.labmate.app.logic

import android.app.*
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioManager
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.os.*
import android.speech.tts.TextToSpeech
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.StorageService
import java.util.*

/**
 * Two-engine voice assistant service:
 *   1. Vosk (offline, lightweight) — listens for "labmate" wake word continuously.
 *   2. Android SpeechRecognizer (online, heavy) — activated for 5 seconds after wake word.
 */
class VoiceAssistantService : Service(), TextToSpeech.OnInitListener {

    companion object {
        private const val TAG = "VoiceAssistant"
        private const val NOTIFICATION_ID = 101
        private const val CHANNEL_ID = "VoiceAssistantChannel"
        private const val WAKE_WORD = "labmate"
        private const val COMMAND_TIMEOUT_MS = 5000L
        private const val SAMPLE_RATE = 16000
    }

    // --- Vosk wake-word engine ---
    private var voskModel: Model? = null
    private var voskRecognizer: Recognizer? = null
    private var audioRecord: AudioRecord? = null
    private var voskThread: Thread? = null
    @Volatile private var isVoskRunning = false

    // --- Heavy SpeechRecognizer (on-demand) ---
    private var speechRecognizer: SpeechRecognizer? = null
    private var recognizerIntent: Intent? = null
    private val commandParser = CommandParser()

    // --- Feedback ---
    private var tts: TextToSpeech? = null
    private var isTtsReady = false
    private var toneGenerator: ToneGenerator? = null
    private var vibrator: Vibrator? = null

    // --- Coroutine and Lifecycle Management ---
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var isDestroyed = false

    // --- Auto-sleep timeout ---
    private val handler = Handler(Looper.getMainLooper())
    private val autoSleepRunnable = Runnable { returnToSleep() }

    // ===================== Service Lifecycle =====================

    override fun onCreate() {
        super.onCreate()
        VoiceAssistantManager.setServiceActive(true)
        createNotificationChannel()

        // Pre-flight check: If permission is missing, prevent starting microphone service type
        val hasMicPermission = androidx.core.content.ContextCompat.checkSelfPermission(
            this,
            android.Manifest.permission.RECORD_AUDIO
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED

        if (!hasMicPermission) {
            Log.e(TAG, "RECORD_AUDIO permission is not granted. Safely stopping service.")
            startForeground(NOTIFICATION_ID, createNotification())
            stopSelf()
            VoiceAssistantManager.setServiceActive(false)
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                startForeground(
                    NOTIFICATION_ID,
                    createNotification(),
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } catch (e: SecurityException) {
                Log.e(TAG, "SecurityException starting foreground service with microphone type, falling back", e)
                startForeground(NOTIFICATION_ID, createNotification())
                stopSelf()
                VoiceAssistantManager.setServiceActive(false)
                return
            }
        } else {
            startForeground(NOTIFICATION_ID, createNotification())
        }

        tts = TextToSpeech(this, this)
        toneGenerator = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 100)
        vibrator = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator

        // Load Vosk model from assets in background, then start wake-word listening
        loadVoskModel()

        serviceScope.launch {
            VoiceAssistantManager.speakRequests.collect { text ->
                speak(text)
            }
        }
    }

    override fun onInit(status: Int) {
        if (isDestroyed) return
        if (status == TextToSpeech.SUCCESS) {
            val result = tts?.setLanguage(Locale("tr", "TR"))
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                Log.e(TAG, "TTS Language not supported")
            } else {
                isTtsReady = true
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.getBooleanExtra("FORCE_LISTEN", false) == true) {
            handler.post { onWakeWordDetected() }
        } else if (intent?.getBooleanExtra("FORCE_SLEEP", false) == true) {
            handler.post { returnToSleep() }
        } else if (intent?.getBooleanExtra("STOP_LISTENING", false) == true) {
            handler.post {
                speechRecognizer?.stopListening()
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        isDestroyed = true
        serviceScope.cancel()
        super.onDestroy()
        VoiceAssistantManager.setServiceActive(false)
        handler.removeCallbacks(autoSleepRunnable)

        // Destroy Vosk engine
        stopVoskListening()
        voskRecognizer?.close()
        voskRecognizer = null
        voskModel?.close()
        voskModel = null

        // Destroy heavy recognizer
        speechRecognizer?.destroy()
        speechRecognizer = null
        recognizerIntent = null

        // Destroy feedback components
        tts?.stop()
        tts?.shutdown()
        tts = null
        toneGenerator?.release()
        toneGenerator = null
        vibrator = null
    }

    // ===================== Vosk Wake-Word Engine =====================

    private fun loadVoskModel() {
        StorageService.unpack(this, "model-tr", "model",
            { model ->
                if (isDestroyed) {
                    try {
                        model.close()
                    } catch (e: Exception) {
                        Log.e(TAG, "Error closing model after service destruction", e)
                    }
                    return@unpack
                }
                Log.d(TAG, "Vosk model loaded successfully")
                voskModel = model
                startVoskListening()
            },
            { e ->
                if (!isDestroyed) {
                    Log.e(TAG, "Failed to load Vosk model", e)
                }
            }
        )
    }

    private fun startVoskListening() {
        if (isDestroyed) return
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            Log.e(TAG, "RECORD_AUDIO izni verilmedi; mikrofon dinlemesi baslatilmadi")
            return
        }
        val model = voskModel ?: return

        val customWake = com.labmate.app.logic.preferences.SettingsManager(this).customWakeWord.lowercase().trim()
        
        try {
            val grammarList = mutableListOf("labmate", "labmeyt", "lab meyt", "lapmeyt", "lap meyt", "lab", "asistan", "[unk]")
            if (customWake.isNotEmpty()) {
                grammarList.add(customWake)
            }
            val grammarJson = grammarList.joinToString(prefix = "[", postfix = "]") { "\"$it\"" }
            
            voskRecognizer = Recognizer(model, SAMPLE_RATE.toFloat(), grammarJson)
            Log.d(TAG, "Vosk recognizer initialized successfully with grammar: $grammarJson")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize Vosk recognizer with grammar, falling back to free-form", e)
            try {
                voskRecognizer = Recognizer(model, SAMPLE_RATE.toFloat())
                Log.d(TAG, "Vosk recognizer initialized in free-form mode")
            } catch (ex: Exception) {
                Log.e(TAG, "Critical: Failed to initialize even free-form Vosk recognizer", ex)
                return
            }
        }

        val bufferSize = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )

        try {
            audioRecord = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize
            )
            if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
                Log.e(TAG, "AudioRecord initialization failed! State is not INITIALIZED.")
                audioRecord?.release()
                audioRecord = null
                return
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create AudioRecord instance", e)
            audioRecord = null
            return
        }

        isVoskRunning = true
        VoiceAssistantManager.setState(VoiceState.SLEEPING)
        Log.d(TAG, "Vosk wake-word listening started")

        voskThread = Thread {
            try {
                audioRecord?.startRecording()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start AudioRecord recording", e)
                isVoskRunning = false
                return@Thread
            }
            val buffer = ShortArray(1024)

            while (isVoskRunning && !isDestroyed) {
                val read = audioRecord?.read(buffer, 0, buffer.size) ?: -1
                if (read > 0) {
                    val isFinal = voskRecognizer?.acceptWaveForm(buffer, read) ?: false

                    val json = if (isFinal) {
                        voskRecognizer?.result ?: ""
                    } else {
                        voskRecognizer?.partialResult ?: ""
                    }

                    if (json.isNotEmpty()) {
                        try {
                            val obj = JSONObject(json)
                            val text = obj.optString("text", obj.optString("partial", ""))
                            val detectedWakeWord = text.contains(WAKE_WORD, ignoreCase = true) ||
                                    text.contains("labmeyt", ignoreCase = true) ||
                                    text.contains("lab meyt", ignoreCase = true) ||
                                    text.contains("lapmeyt", ignoreCase = true) ||
                                    text.contains("lap meyt", ignoreCase = true) ||
                                    text.contains("asistan", ignoreCase = true) ||
                                    (customWake.isNotEmpty() && text.contains(customWake, ignoreCase = true))

                            if (detectedWakeWord) {
                                if (com.labmate.app.BuildConfig.DEBUG) Log.d(TAG, "Wake word detected by Vosk: $text")
                                handler.post { onWakeWordDetected() }
                                break  // Exit the Vosk loop
                            }
                        } catch (_: Exception) {}
                    }
                }
            }
        }.also { it.start() }
    }

    private fun stopVoskListening() {
        isVoskRunning = false
        try {
            audioRecord?.stop()
        } catch (_: Exception) {}
        audioRecord?.release()
        audioRecord = null
        voskThread?.interrupt()
        voskThread = null
        voskRecognizer?.close()
        voskRecognizer = null
    }

    // ===================== Wake Word Handshake =====================

    private fun onWakeWordDetected() {
        // 1. Pause Vosk
        stopVoskListening()

        // 2. Haptic feedback
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator?.vibrate(VibrationEffect.createOneShot(100, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            vibrator?.vibrate(100)
        }

        // 3. Beep sound
        toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 200)

        // 4. Update state
        VoiceAssistantManager.setWakeWordDetected(true)
        VoiceAssistantManager.setState(VoiceState.LISTENING)
        Log.d(TAG, "Handshake: Vosk paused, scheduling heavy recognizer in 150ms")

        // 5. Start the heavy SpeechRecognizer with 150ms delay to prevent audio resource lock contention
        handler.postDelayed({
            if (!isDestroyed) {
                startHeavyRecognizer()
            }
        }, 150)

        // 6. Schedule auto-sleep timeout
        handler.postDelayed(autoSleepRunnable, COMMAND_TIMEOUT_MS)
    }

    // ===================== Heavy SpeechRecognizer (5s burst) =====================

    private fun startHeavyRecognizer() {
        if (isDestroyed) return
        // Safe clean up of any active/existing recognizer before recreating to prevent multiple listening instances
        try {
            speechRecognizer?.setRecognitionListener(null)
            speechRecognizer?.destroy()
        } catch (e: Exception) {
            Log.e(TAG, "Error cleaning up previous speech recognizer", e)
        }
        speechRecognizer = null

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Log.e(TAG, "SpeechRecognizer is NOT available on this device!")
            returnToSleep()
            return
        }

        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
        recognizerIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, COMMAND_TIMEOUT_MS)
        }

        speechRecognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                Log.d(TAG, "Heavy recognizer: ready")
            }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {
                VoiceAssistantManager.setRmsAmplitude(rmsdB)
            }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                val errorMsg = when (error) {
                    SpeechRecognizer.ERROR_AUDIO -> "Ses kaydı hatası"
                    SpeechRecognizer.ERROR_CLIENT -> "İstemci hatası"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Mikrofon izni verilmedi"
                    SpeechRecognizer.ERROR_NETWORK -> "Ağ bağlantısı yok"
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Ağ zaman aşımı"
                    SpeechRecognizer.ERROR_NO_MATCH -> "Ses tanınamadı"
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Ses tanıma servisi meşgul"
                    SpeechRecognizer.ERROR_SERVER -> "Sunucu hatası"
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Konuşma algılanamadı"
                    else -> "Bilinmeyen hata: $error"
                }
                Log.e(TAG, "Heavy recognizer error: $errorMsg ($error)")
                returnToSleep()
            }

            override fun onResults(results: Bundle?) {
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                matches?.firstOrNull()?.let { text ->
                    if (com.labmate.app.BuildConfig.DEBUG) Log.d(TAG, "Heavy recognizer result: $text")
                    processCommand(text)
                }
                returnToSleep()
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                matches?.firstOrNull()?.let { text ->
                    serviceScope.launch { VoiceAssistantManager.emitRecognizedText(text) }

                    // Handle alarm state even during partial results
                    val state = VoiceAssistantManager.state.value
                    if (state == VoiceState.RINGING) {
                        val input = text.lowercase()
                        if (input.contains("sus") || input.contains("tamam") || input.contains("durdur") || input.contains("kapat")) {
                            broadcastIntent(CommandParser.GlobalVoiceIntent.StopAlarm)
                            VoiceAssistantManager.setState(VoiceState.SLEEPING)
                        }
                    }
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        speechRecognizer?.startListening(recognizerIntent)
    }

    private fun processCommand(text: String) {
        val input = text.lowercase()
        if (com.labmate.app.BuildConfig.DEBUG) Log.d(TAG, "Processing command: $input")

        serviceScope.launch { VoiceAssistantManager.emitRecognizedText(text) }

        val state = VoiceAssistantManager.state.value
        if (state == VoiceState.RINGING) {
            if (input.contains("sus") || input.contains("tamam") || input.contains("durdur") || input.contains("kapat")) {
                broadcastIntent(CommandParser.GlobalVoiceIntent.StopAlarm)
                VoiceAssistantManager.setState(VoiceState.SLEEPING)
                return
            }
        }

        val intent = commandParser.parse(input, com.labmate.app.logic.preferences.SettingsManager(this))
        when (intent) {
            is CommandParser.GlobalVoiceIntent.GoToTimer -> {
                broadcastIntent(intent)
                speak("Zamanlayıcı kurulumu. Süreyi söyleyin.")
            }
            is CommandParser.LocalVoiceIntent.Unknown -> {
                if (com.labmate.app.BuildConfig.DEBUG) Log.d(TAG, "Unknown command: $input")
            }
            else -> {
                if (com.labmate.app.BuildConfig.DEBUG) Log.d(TAG, "Executing intent: $intent")
                broadcastIntent(intent)
            }
        }

        VoiceAssistantManager.setWakeWordDetected(false)
    }

    // ===================== Auto-Sleep =====================

    private fun returnToSleep() {
        handler.removeCallbacks(autoSleepRunnable)

        // Destroy heavy recognizer immediately
        speechRecognizer?.setRecognitionListener(null)
        speechRecognizer?.destroy()
        speechRecognizer = null
        recognizerIntent = null

        VoiceAssistantManager.setWakeWordDetected(false)
        Log.d(TAG, "Auto-sleep: heavy recognizer destroyed, returning to Vosk")

        // Resume Vosk wake-word listening
        startVoskListening()
    }

    // ===================== Broadcast Helpers =====================

    private fun broadcastIntent(intent: CommandParser.VoiceIntent) {
        serviceScope.launch {
            when (intent) {
                is CommandParser.GlobalVoiceIntent -> VoiceAssistantManager.emitGlobalEvent(intent)
                is CommandParser.LocalVoiceIntent -> VoiceAssistantManager.emitLocalEvent(intent)
            }
        }
    }

    private fun speak(text: String) {
        if (isTtsReady) {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, null)
        }
    }

    // ===================== Notification =====================

    private fun createNotificationChannel() {
        val serviceChannel = NotificationChannel(
            CHANNEL_ID, "LabMate Sesli Asistan",
            NotificationManager.IMPORTANCE_LOW
        )
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(serviceChannel)
    }

    private fun createNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("LabMate Aktif")
            .setContentText("Mikrofon kullanılıyor")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .build()
    }
}
