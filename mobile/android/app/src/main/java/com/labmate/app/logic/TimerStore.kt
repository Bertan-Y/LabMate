package com.labmate.app.logic

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.labmate.app.ui.viewmodel.ActiveTimer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object TimerStore {
    private const val PREF_NAME = "labmate_active_timers"
    private const val KEY_TIMERS = "active_timers_list"
    private const val KEY_HANDLED_TIMER_IDS = "handled_timer_ids"
    private const val MAX_HANDLED_IDS = 50
    private val gson = Gson()
    private val handledTimerIds: MutableSet<String> = LinkedHashSet()
    private var handledLoaded: Boolean = false
    private val _storeVersion = MutableStateFlow(0L)
    val storeVersion: StateFlow<Long> = _storeVersion.asStateFlow()

    @Synchronized
    fun saveTimers(context: Context, timers: List<ActiveTimer>) {
        try {
            val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val json = gson.toJson(timers)
            prefs.edit().putString(KEY_TIMERS, json).apply()
            _storeVersion.value++
        } catch (_: Exception) {}
    }

    @Synchronized
    fun loadTimers(context: Context): List<ActiveTimer> {
        return try {
            val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val json = prefs.getString(KEY_TIMERS, null) ?: return emptyList()
            val type = object : TypeToken<List<ActiveTimer>>() {}.type
            gson.fromJson<List<ActiveTimer>>(json, type) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun removeTimer(context: Context, timerId: String) {
        val current = loadTimers(context).filter { it.id != timerId }
        saveTimers(context, current)
        com.labmate.app.widget.WidgetUpdater.updateWidgets(context)
    }

    @Synchronized
    fun addOrUpdateTimer(context: Context, timer: ActiveTimer) {
        val current = loadTimers(context).filter { it.id != timer.id } + timer
        saveTimers(context, current)
        com.labmate.app.widget.WidgetUpdater.updateWidgets(context)
    }

    @Synchronized
    fun markTimerHandled(context: Context, timerId: String) {
        if (timerId.isBlank()) return
        ensureHandledLoaded(context)
        handledTimerIds.remove(timerId)
        handledTimerIds.add(timerId)
        while (handledTimerIds.size > MAX_HANDLED_IDS) {
            val iterator = handledTimerIds.iterator()
            if (iterator.hasNext()) {
                iterator.next()
                iterator.remove()
            } else {
                break
            }
        }
        persistHandledIds(context)
    }

    @Synchronized
    fun isTimerHandled(context: Context, timerId: String): Boolean {
        if (timerId.isBlank()) return false
        ensureHandledLoaded(context)
        return handledTimerIds.contains(timerId)
    }

    @Synchronized
    fun clearTimerHandled(context: Context, timerId: String) {
        if (timerId.isBlank()) return
        ensureHandledLoaded(context)
        if (handledTimerIds.remove(timerId)) {
            persistHandledIds(context)
        }
    }

    private fun ensureHandledLoaded(context: Context) {
        if (handledLoaded) return
        handledLoaded = true
        try {
            val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val json = prefs.getString(KEY_HANDLED_TIMER_IDS, null) ?: return
            val type = object : TypeToken<List<String>>() {}.type
            val loaded = gson.fromJson<List<String>>(json, type) ?: return
            val trimmed = if (loaded.size > MAX_HANDLED_IDS) {
                loaded.takeLast(MAX_HANDLED_IDS)
            } else {
                loaded
            }
            handledTimerIds.addAll(trimmed.filter { it.isNotBlank() })
        } catch (_: Exception) {
        }
    }

    private fun persistHandledIds(context: Context) {
        try {
            val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            prefs.edit().putString(KEY_HANDLED_TIMER_IDS, gson.toJson(handledTimerIds.toList())).apply()
        } catch (_: Exception) {
        }
    }
}
