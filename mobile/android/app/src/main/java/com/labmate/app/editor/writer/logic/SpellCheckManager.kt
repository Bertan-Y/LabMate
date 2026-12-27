package com.labmate.app.editor.writer.logic

import android.content.Context
import android.view.textservice.SentenceSuggestionsInfo
import android.view.textservice.SpellCheckerSession
import android.view.textservice.TextInfo
import android.view.textservice.TextServicesManager

class SpellCheckManager(context: Context, private val listener: SpellCheckListener) : 
    SpellCheckerSession.SpellCheckerSessionListener {

    private val tsm = context.getSystemService(Context.TEXT_SERVICES_MANAGER_SERVICE) as TextServicesManager
    private var session: SpellCheckerSession? = null

    interface SpellCheckListener {
        fun onSuggestionsFound(suggestions: Array<out SentenceSuggestionsInfo>?)
    }

    fun startSession() {
        session = tsm.newSpellCheckerSession(null, null, this, true)
    }

    fun checkText(text: String) {
        session?.getSentenceSuggestions(arrayOf(TextInfo(text)), 5)
    }

    fun close() {
        session?.close()
    }

    override fun onGetSuggestions(results: Array<out android.view.textservice.SuggestionsInfo>?) {
        // Handle word-based suggestions if needed
    }

    override fun onGetSentenceSuggestions(results: Array<out SentenceSuggestionsInfo>?) {
        listener.onSuggestionsFound(results)
    }
}
