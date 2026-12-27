package com.labmate.app.assistant

import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.labmate.app.data.LabMateRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class VoiceAssistantViewModel(
    application: Application,
    private val repository: LabMateRepository
) : AndroidViewModel(application) {

    private val parser = VoiceCommandParser(application)
    private val mathEngine = LabMathEngine()
    private val tts = TextToSpeechManager(application)
    
    // ProcedureReader tts almadan tanımlandı
    private val procedureReader = ProcedureReader(repository)
    private val notebookReader = NotebookReader(repository)
    private val recognizer = SpeechRecognizer.createSpeechRecognizer(application)

    // Aktif proje ID (dışarıdan set edilir)
    var activeProjectId: String? = null

    val assistantState = MutableStateFlow<AssistantState>(AssistantState.Idle)
    val lastResponse = MutableStateFlow<String>("")
    val currentStep = MutableStateFlow<Pair<Int,Int>?>(null) // (mevcut, toplam)
    val isListening = MutableStateFlow(false)

    init { setupRecognizer() }

    // Mikrofon başlat
    fun startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(getApplication())) {
            respond("Ses tanıma bu cihazda kullanılamıyor.")
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "tr-TR")
            // EXTRA_ALSO_RECOGNIZE_LANGUAGE is API 33+, use literal string for backward compatibility or remove
            putExtra("android.speech.extra.ALSO_RECOGNIZE_LANGUAGE", arrayOf("en-US"))
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        assistantState.value = AssistantState.Listening
        isListening.value = true
        recognizer.startListening(intent)
    }

    fun stopListening() {
        recognizer.stopListening()
        isListening.value = false
    }

    // Komutu işle
    fun processCommand(spokenText: String) {
        viewModelScope.launch {
            assistantState.value = AssistantState.Processing
            val command = parser.parse(spokenText)
            handleCommand(command)
        }
    }

    private suspend fun handleCommand(command: AssistantCommand) {
        val projectId = activeProjectId

        when (command) {

            // ── PROSEDÜR ───────────────────────────────────
            is AssistantCommand.ReadProcedure -> {
                if (projectId == null) {
                    respond("Lütfen önce bir proje açın.")
                    return
                }
                val result = procedureReader.startProcedure(
                    projectId, command.procedureName
                )
                respondWithResult(result)
            }

            AssistantCommand.NextStep -> {
                val result = procedureReader.nextStep()
                respondWithResult(result)
                currentStep.value = procedureReader.getCurrentProgress()
            }

            AssistantCommand.PreviousStep -> {
                val result = procedureReader.previousStep()
                respondWithResult(result)
                currentStep.value = procedureReader.getCurrentProgress()
            }

            AssistantCommand.RepeatStep -> {
                val result = procedureReader.readCurrentStep()
                respondWithResult(result)
            }

            is AssistantCommand.GoToStep -> {
                val result = procedureReader.goToStep(command.stepNumber)
                respondWithResult(result)
                currentStep.value = procedureReader.getCurrentProgress()
            }

            AssistantCommand.StopProcedure -> {
                val result = procedureReader.stopProcedure()
                respondWithResult(result)
                currentStep.value = null
            }
            
            AssistantCommand.StartProcedure -> {
                 if (projectId == null) {
                    respond("Lütfen önce bir proje açın.")
                    return
                }
                val result = procedureReader.startProcedure(
                    projectId, null
                )
                respondWithResult(result)
            }

            // ── LAB DEFTERİ ────────────────────────────────
            AssistantCommand.ReadLastNote -> {
                if (projectId == null) {
                    respond("Lütfen önce bir proje açın."); return
                }
                val text = notebookReader.readLastNote(projectId)
                respond(text)
            }

            is AssistantCommand.SearchNote -> {
                if (projectId == null) {
                    respond("Lütfen önce bir proje açın."); return
                }
                val text = notebookReader.searchNotes(projectId, command.keyword)
                respond(text)
            }

            AssistantCommand.ListRecentNotes -> {
                if (projectId == null) {
                    respond("Lütfen önce bir proje açın."); return
                }
                val text = notebookReader.listRecentNotes(projectId)
                respond(text)
            }

            is AssistantCommand.ReadNoteByDate -> {
                if (projectId == null) {
                    respond("Lütfen önce bir proje açın."); return
                }
                // Implement if notebookReader supports it, or generic response
                respond("Belirtilen tarihli notlar aranıyor...")
            }

            // ── MATEMATİK ──────────────────────────────────
            is AssistantCommand.Calculate -> {
                val result = mathEngine.calculate(command.expression)
                tts.speakMathResult(result)
                lastResponse.value = when (result) {
                    is MathResult.Success -> result.explanation
                    is MathResult.Error   -> result.message
                }
            }

            is AssistantCommand.MolarMassCalc -> {
                val result = mathEngine.calculateMoles(
                    command.mass, command.molarMass
                )
                tts.speakMathResult(result)
                lastResponse.value = when (result) {
                    is MathResult.Success -> result.explanation
                    is MathResult.Error   -> result.message
                }
            }

            is AssistantCommand.DilutionCalc -> {
                val result = mathEngine.calculateDilution(
                    command.c1, command.v1, command.c2, command.v2
                )
                tts.speakMathResult(result)
                lastResponse.value = when (result) {
                    is MathResult.Success -> result.explanation
                    is MathResult.Error   -> result.message
                }
            }

            is AssistantCommand.RatioCalc -> {
                val result = mathEngine.calculateRatio(
                    command.a, command.b, command.c
                )
                tts.speakMathResult(result)
                lastResponse.value = when (result) {
                    is MathResult.Success -> result.explanation
                    is MathResult.Error   -> result.message
                }
            }

            is AssistantCommand.PercentCalc -> {
                val result = mathEngine.calculatePercent(
                    command.value, command.total
                )
                tts.speakMathResult(result)
                lastResponse.value = when (result) {
                    is MathResult.Success -> result.explanation
                    is MathResult.Error   -> result.message
                }
            }

            is AssistantCommand.UnitConversion -> {
                val result = mathEngine.convertUnit(
                    command.value, command.fromUnit, command.toUnit
                )
                tts.speakMathResult(result)
                lastResponse.value = when (result) {
                    is MathResult.Success -> result.explanation
                    is MathResult.Error   -> result.message
                }
            }

            // ── GENEL ──────────────────────────────────────
            AssistantCommand.Help -> tts.speakHelp(
                TextToSpeechManager.AssistantLanguage.TURKISH
            )

            is AssistantCommand.OpenFile ->
                respond("Dosya açma komutu alındı: ${command.fileName}")

            AssistantCommand.Unknown ->
                respond("Komutu anlayamadım. 'Yardım' diyerek " +
                        "kullanabileceğiniz komutları öğrenebilirsiniz.")
        }

        assistantState.value = AssistantState.Idle
    }

    private fun respond(text: String) {
        lastResponse.value = text
        tts.speak(text)
        assistantState.value = AssistantState.Idle
    }

    private fun respondWithResult(result: ReaderResult) {
        lastResponse.value = result.text
        tts.speak(result.text)
    }

    private fun setupRecognizer() {
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                val text = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull() ?: return
                isListening.value = false
                processCommand(text)
            }
            override fun onError(error: Int) {
                isListening.value = false
                assistantState.value = AssistantState.Idle
                if (error != SpeechRecognizer.ERROR_NO_MATCH) {
                    respond("Ses algılanamadı, lütfen tekrar deneyin.")
                }
            }
            override fun onPartialResults(partial: Bundle?) {
                // İsteğe bağlı: anlık transkript göster
                val text = partial
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                if (text != null) lastResponse.value = "[$text...]"
            }
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
    }

    override fun onCleared() {
        recognizer.destroy()
        tts.destroy()
        super.onCleared()
    }
}

sealed class AssistantState {
    object Idle : AssistantState()
    object Listening : AssistantState()
    object Processing : AssistantState()
}
