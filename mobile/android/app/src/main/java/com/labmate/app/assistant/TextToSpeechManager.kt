package com.labmate.app.assistant

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

class TextToSpeechManager(context: Context) : TextToSpeech.OnInitListener {

    private var tts: TextToSpeech = TextToSpeech(context, this)
    private var currentLang: AssistantLanguage = AssistantLanguage.TURKISH
    private var isReady = false
    private val queue = mutableListOf<String>()

    enum class AssistantLanguage { TURKISH, ENGLISH }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            setLanguage(currentLang)
            isReady = true
            // Kuyrukta bekleyen varsa hepsini oku
            queue.forEach { speak(it) }
            queue.clear()
        }
    }

    fun setLanguage(lang: AssistantLanguage) {
        currentLang = lang
        val locale = when (lang) {
            AssistantLanguage.TURKISH -> Locale("tr", "TR")
            AssistantLanguage.ENGLISH -> Locale.US
        }
        val result = tts.setLanguage(locale)
        if (result == TextToSpeech.LANG_MISSING_DATA ||
            result == TextToSpeech.LANG_NOT_SUPPORTED) {
            // Türkçe yoksa İngilizce'ye düş
            tts.setLanguage(Locale.US)
        }
        tts.setSpeechRate(0.95f)   // Biraz yavaş, anlaşılır
        tts.setPitch(1.0f)
    }

    fun speak(text: String, flush: Boolean = true) {
        if (!isReady) { queue.add(text); return }
        val mode = if (flush) TextToSpeech.QUEUE_FLUSH
                   else TextToSpeech.QUEUE_ADD
        tts.speak(text, mode, null, "labmate_${System.currentTimeMillis()}")
    }

    fun speakMathResult(result: MathResult) {
        when (result) {
            is MathResult.Success -> speak(result.explanation)
            is MathResult.Error   -> speak("Hesaplama hatası: ${result.message}")
        }
    }

    fun stop() { tts.stop() }

    fun destroy() {
        tts.stop()
        tts.shutdown()
    }

    fun isSpeaking(): Boolean = tts.isSpeaking

    // Yardım metni
    fun speakHelp(lang: AssistantLanguage) {
        val text = when (lang) {
            AssistantLanguage.TURKISH -> """
                Kullanabileceğiniz komutlar:
                Prosedür için: prosedürü başlat, sonraki adım, önceki adım, tekrar oku.
                Lab defteri için: son notu oku, not ara, notları listele.
                Matematik için: hesapla, kaç mol, seyreltme hesapla, oran hesapla.
                Dil değiştirmek için: Türkçe veya İngilizce deyin.
            """.trimIndent()
            AssistantLanguage.ENGLISH -> """
                Available commands:
                For procedures: start procedure, next step, previous step, repeat.
                For lab notebook: read last note, search notes, list notes.
                For math: calculate, how many moles, dilution, ratio.
            """.trimIndent()
        }
        speak(text)
    }
}
