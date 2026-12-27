package com.labmate.app.logic

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.labmate.app.ui.viewmodel.ActiveTimer
import com.labmate.app.widget.WidgetUpdater
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TimerStoreTest {

    private lateinit var prefsMap: LinkedHashMap<String, Any?>
    private lateinit var context: Context

    @Before
    fun setUp() {
        mockkObject(WidgetUpdater)
        every { WidgetUpdater.updateWidgets(any()) } just Runs

        prefsMap = linkedMapOf()
        context = buildPrefsContext(prefsMap)
        resetTimerStoreHandledState()
    }

    @After
    fun tearDown() {
        resetTimerStoreHandledState()
        unmockkObject(WidgetUpdater)
    }

    @Suppress("UNCHECKED_CAST")
    private fun resetTimerStoreHandledState() {
        val idsField = TimerStore::class.java.getDeclaredField("handledTimerIds")
        idsField.isAccessible = true
        (idsField.get(TimerStore) as MutableSet<String>).clear()

        val loadedField = TimerStore::class.java.getDeclaredField("handledLoaded")
        loadedField.isAccessible = true
        loadedField.setBoolean(TimerStore, false)
    }

    private fun buildPrefsContext(store: MutableMap<String, Any?>): Context {
        val editor = mockk<SharedPreferences.Editor>(relaxed = true)
        every { editor.putString(any(), any()) } answers {
            val key = firstArg<String>()
            val value = secondArg<String?>()
            if (value == null) store.remove(key) else store[key] = value
            editor
        }
        every { editor.apply() } just Runs

        val prefs = mockk<SharedPreferences>()
        every { prefs.edit() } returns editor
        every { prefs.getString(any(), any()) } answers {
            store[firstArg()] as? String ?: secondArg()
        }

        val ctx = mockk<Context>()
        every { ctx.getSharedPreferences("labmate_active_timers", Context.MODE_PRIVATE) } returns prefs
        return ctx
    }

    private fun sampleTimer(
        id: String,
        label: String = "İnkübasyon",
        totalSeconds: Int = 300,
        endTime: Long = 1_700_000_300_000L
    ) = ActiveTimer(
        id = id,
        label = label,
        totalSeconds = totalSeconds,
        remainingSeconds = totalSeconds,
        endTime = endTime
    )

    @Test
    fun `markTimerHandled isTimerHandled ve clearTimerHandled durumu yonetir`() {
        assertFalse(TimerStore.isTimerHandled(context, "t-1"))

        TimerStore.markTimerHandled(context, "t-1")
        assertTrue(TimerStore.isTimerHandled(context, "t-1"))
        assertFalse(TimerStore.isTimerHandled(context, "t-2"))

        TimerStore.clearTimerHandled(context, "t-1")
        assertFalse(TimerStore.isTimerHandled(context, "t-1"))
    }

    @Test
    fun `bos timerId islenmis olarak isaretlenmez`() {
        TimerStore.markTimerHandled(context, "")
        TimerStore.markTimerHandled(context, "   ")
        assertFalse(TimerStore.isTimerHandled(context, ""))
        assertFalse(TimerStore.isTimerHandled(context, "   "))
        TimerStore.clearTimerHandled(context, "")
    }

    @Test
    fun `islenmis timer gecmisi en fazla 50 kayitla sinirlidir`() {
        for (i in 1..55) {
            TimerStore.markTimerHandled(context, "timer-$i")
        }

        for (i in 1..5) {
            assertFalse("En eski kayıt (timer-$i) atılmış olmalı", TimerStore.isTimerHandled(context, "timer-$i"))
        }
        for (i in 6..55) {
            assertTrue("Son 50 kayıt (timer-$i) korunmalı", TimerStore.isTimerHandled(context, "timer-$i"))
        }

        // Eski kayıt tekrar işaretlendiğinde en güncel sıraya taşınır ve bir sonraki eklemede korunur.
        TimerStore.markTimerHandled(context, "timer-6")
        TimerStore.markTimerHandled(context, "timer-56")

        assertTrue(TimerStore.isTimerHandled(context, "timer-6"))
        assertFalse(TimerStore.isTimerHandled(context, "timer-7"))
        assertTrue(TimerStore.isTimerHandled(context, "timer-56"))
    }

    @Test
    fun `handledTimerIds soguk baslatmada SharedPreferences uzerinden yuklenir ve kirpilir`() {
        val persisted = (1..60).map { "persisted-$it" }
        prefsMap["handled_timer_ids"] = Gson().toJson(persisted)

        for (i in 1..10) {
            assertFalse(TimerStore.isTimerHandled(context, "persisted-$i"))
        }
        for (i in 11..60) {
            assertTrue(TimerStore.isTimerHandled(context, "persisted-$i"))
        }
    }

    @Test
    fun `addOrUpdateTimer ve removeTimer storeVersion artirir ve listeyi gunceller`() {
        val v0 = TimerStore.storeVersion.value
        val t1 = sampleTimer("t1", label = "İlk")
        val t2 = sampleTimer("t2", label = "İkinci")

        TimerStore.addOrUpdateTimer(context, t1)
        assertEquals(v0 + 1, TimerStore.storeVersion.value)
        assertEquals(listOf(t1), TimerStore.loadTimers(context))

        TimerStore.addOrUpdateTimer(context, t2)
        assertEquals(v0 + 2, TimerStore.storeVersion.value)
        assertEquals(listOf(t1, t2), TimerStore.loadTimers(context))

        val t1Updated = t1.copy(label = "Güncel", endTime = t1.endTime + 60_000L)
        TimerStore.addOrUpdateTimer(context, t1Updated)
        assertEquals(v0 + 3, TimerStore.storeVersion.value)
        assertEquals(listOf(t2, t1Updated), TimerStore.loadTimers(context))

        TimerStore.removeTimer(context, "t2")
        assertEquals(v0 + 4, TimerStore.storeVersion.value)
        assertEquals(listOf(t1Updated), TimerStore.loadTimers(context))

        verify(exactly = 4) { WidgetUpdater.updateWidgets(context) }
    }
}
