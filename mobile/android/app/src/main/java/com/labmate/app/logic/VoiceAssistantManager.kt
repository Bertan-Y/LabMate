package com.labmate.app.logic

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

enum class VoiceState {
    SLEEPING,   // Vosk wake-word engine active (low power)
    LISTENING,  // Heavy SpeechRecognizer active (5s window)
    RINGING     // Alarm is going off
}

/**
 * Singleton to bridge voice commands and status to the UI.
 */
object VoiceAssistantManager {
    private val _state = MutableStateFlow(VoiceState.SLEEPING)
    val state = _state.asStateFlow()

    private val isLocalListenerActive = AtomicBoolean(false)

    private val _globalVoiceEvents = MutableSharedFlow<CommandParser.GlobalVoiceIntent>(extraBufferCapacity = 1)
    val globalVoiceEvents = _globalVoiceEvents.asSharedFlow()

    private val _localVoiceEvents = MutableSharedFlow<CommandParser.LocalVoiceIntent>(extraBufferCapacity = 1)
    val localVoiceEvents = _localVoiceEvents.asSharedFlow()

    private val _isWakeWordDetected = MutableStateFlow(false)
    val isWakeWordDetected = _isWakeWordDetected.asStateFlow()

    private val _rmsAmplitude = MutableStateFlow(0f)
    val rmsAmplitude = _rmsAmplitude.asStateFlow()

    private val _isServiceActive = MutableStateFlow(false)
    val isServiceActive = _isServiceActive.asStateFlow()

    private val _lastRecognizedText = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val lastRecognizedText = _lastRecognizedText.asSharedFlow()

    private val _speakRequests = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val speakRequests = _speakRequests.asSharedFlow()

    suspend fun emitGlobalEvent(intent: CommandParser.GlobalVoiceIntent) {
        _globalVoiceEvents.emit(intent)
    }

    suspend fun emitLocalEvent(intent: CommandParser.LocalVoiceIntent) {
        _localVoiceEvents.emit(intent)
    }

    suspend fun speak(text: String) {
        _speakRequests.emit(text)
    }

    @Deprecated("No longer used, UI now collects events safely via lifecycle-bound flow collection.", ReplaceWith("true"))
    fun claimVoiceListener(): Boolean {
        return true
    }

    @Deprecated("No longer used, UI now cancels lifecycle collection automatically.")
    fun releaseVoiceListener() {
        // No-op
    }

    suspend fun emitRecognizedText(text: String) {
        _lastRecognizedText.emit(text)
    }

    fun setWakeWordDetected(detected: Boolean) {
        _isWakeWordDetected.value = detected
    }

    fun setRmsAmplitude(value: Float) {
        _rmsAmplitude.value = value
    }

    fun setServiceActive(active: Boolean) {
        _isServiceActive.value = active
    }

    fun setState(state: VoiceState) {
        _state.value = state
    }
}
