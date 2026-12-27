package com.labmate.app.logic.receiver

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import com.labmate.app.logic.TimerStore
import com.labmate.app.ui.viewmodel.ActiveTimer
import com.labmate.app.widget.WidgetUpdater
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkObject
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TimerReceiverTest {

    private lateinit var prefsMap: LinkedHashMap<String, Any?>
    private lateinit var notificationManager: NotificationManager
    private lateinit var context: Context
    private lateinit var receiver: TimerReceiver

    @Before
    fun setUp() {
        mockkObject(WidgetUpdater)
        every { WidgetUpdater.updateWidgets(any()) } just Runs

        mockkObject(TimerAlarmHelper)
        every { TimerAlarmHelper.cancelTimerAlarm(any(), any()) } just Runs
        every {
            TimerAlarmHelper.scheduleTimerAlarm(any(), any(), any(), any(), any(), any(), any(), any())
        } just Runs

        mockkObject(AlarmService.Companion)
        every { AlarmService.startAlarm(any(), any(), any(), any(), any(), any(), any()) } just Runs
        every { AlarmService.stopAlarm(any(), any()) } just Runs

        prefsMap = linkedMapOf()
        notificationManager = mockk(relaxed = true)
        context = buildContext(prefsMap, notificationManager)
        receiver = TimerReceiver()
        resetTimerStoreHandledState()
    }

    @After
    fun tearDown() {
        resetTimerStoreHandledState()
        unmockkObject(AlarmService.Companion)
        unmockkObject(TimerAlarmHelper)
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

    private fun buildContext(
        store: MutableMap<String, Any?>,
        nm: NotificationManager
    ): Context {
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

        return mockk {
            every { getSharedPreferences("labmate_active_timers", Context.MODE_PRIVATE) } returns prefs
            every { getSystemService(Context.NOTIFICATION_SERVICE) } returns nm
        }
    }

    private fun buildIntent(
        action: String? = null,
        timerId: String? = null,
        timerLabel: String? = null,
        projectId: String? = null,
        experimentId: String? = null,
        procedureIndex: Int? = null,
        stepIndex: Int? = null
    ): Intent = mockk {
        every { this@mockk.action } returns action
        every { getStringExtra("TIMER_ID") } returns timerId
        every { getStringExtra("TIMER_LABEL") } returns timerLabel
        every { getStringExtra("PROJECT_ID") } returns projectId
        every { getStringExtra("EXPERIMENT_ID") } returns experimentId
        every { hasExtra("PROCEDURE_INDEX") } returns (procedureIndex != null)
        every { getIntExtra("PROCEDURE_INDEX", -1) } returns (procedureIndex ?: -1)
        every { hasExtra("STEP_INDEX") } returns (stepIndex != null)
        every { getIntExtra("STEP_INDEX", -1) } returns (stepIndex ?: -1)
    }

    @Test
    fun `onReceive ayni timerId icin cift alarm tetiklemesini engeller`() {
        val timerId = "timer-dup-1"
        TimerStore.addOrUpdateTimer(
            context,
            ActiveTimer(timerId, "Santrifüj", 60, 60, System.currentTimeMillis() + 60_000L)
        )
        val intent = buildIntent(
            action = null,
            timerId = timerId,
            timerLabel = "Santrifüj",
            projectId = "p1",
            experimentId = "e1",
            procedureIndex = 2,
            stepIndex = 4
        )

        receiver.onReceive(context, intent)

        assertTrue(TimerStore.isTimerHandled(context, timerId))
        assertTrue(TimerStore.loadTimers(context).none { it.id == timerId })
        verify(exactly = 1) { TimerAlarmHelper.cancelTimerAlarm(context, timerId) }
        verify(exactly = 1) {
            AlarmService.startAlarm(context, timerId, "Santrifüj", "p1", "e1", 2, 4)
        }

        // İkinci teslimat aynı timerId için erken dönmeli ve tekrar startAlarm çağırmamalı.
        receiver.onReceive(context, intent)

        verify(exactly = 1) {
            AlarmService.startAlarm(any(), any(), any(), any(), any(), any(), any())
        }
    }

    @Test
    fun `ACTION_DISMISS zamanlayiciyi temizler alarmi durdurur ve bildirimleri iptal eder`() {
        val timerId = "timer-dismiss-1"
        TimerStore.addOrUpdateTimer(
            context,
            ActiveTimer(timerId, "Etüv", 120, 120, System.currentTimeMillis() + 120_000L)
        )
        val intent = buildIntent(
            action = TimerReceiver.ACTION_DISMISS,
            timerId = timerId,
            timerLabel = "Etüv"
        )

        receiver.onReceive(context, intent)

        assertTrue(TimerStore.isTimerHandled(context, timerId))
        assertTrue(TimerStore.loadTimers(context).none { it.id == timerId })
        verify(exactly = 1) { TimerAlarmHelper.cancelTimerAlarm(context, timerId) }
        verify(exactly = 1) { AlarmService.stopAlarm(context, timerId) }
        verify(exactly = 1) { notificationManager.cancel(timerId.hashCode()) }
        verify(exactly = 1) { notificationManager.cancel(AlarmService.NOTIFICATION_ID) }
        verify(exactly = 0) {
            AlarmService.startAlarm(any(), any(), any(), any(), any(), any(), any())
        }
    }

    @Test
    fun `ACTION_SNOOZE_5M eski alarmi kapatir ve 5 dakikalik yeni zamanlayici planlar`() {
        val oldTimerId = "timer-snooze-old"
        TimerStore.addOrUpdateTimer(
            context,
            ActiveTimer(oldTimerId, "PCR", 300, 300, System.currentTimeMillis())
        )
        val intent = buildIntent(
            action = TimerReceiver.ACTION_SNOOZE_5M,
            timerId = oldTimerId,
            timerLabel = "PCR",
            projectId = "proj-9",
            experimentId = "exp-3",
            procedureIndex = 1,
            stepIndex = 2
        )

        val before = System.currentTimeMillis()
        receiver.onReceive(context, intent)
        val after = System.currentTimeMillis()

        assertTrue(TimerStore.isTimerHandled(context, oldTimerId))
        verify(exactly = 1) { AlarmService.stopAlarm(context, oldTimerId) }
        verify(exactly = 1) { TimerAlarmHelper.cancelTimerAlarm(context, oldTimerId) }
        verify(exactly = 1) { notificationManager.cancel(oldTimerId.hashCode()) }
        verify(exactly = 1) { notificationManager.cancel(AlarmService.NOTIFICATION_ID) }

        val activeTimers = TimerStore.loadTimers(context)
        assertEquals(1, activeTimers.size)
        val snoozed = activeTimers.first()
        assertFalse(snoozed.id == oldTimerId)
        assertFalse(TimerStore.isTimerHandled(context, snoozed.id))
        assertEquals("PCR (+5 dk)", snoozed.label)
        assertEquals(300, snoozed.totalSeconds)
        assertEquals(300, snoozed.remainingSeconds)
        assertEquals("proj-9", snoozed.projectId)
        assertEquals("exp-3", snoozed.experimentId)
        assertEquals(1, snoozed.procedureIndex)
        assertEquals(2, snoozed.stepIndex)
        assertTrue(snoozed.endTime in (before + 300_000L)..(after + 300_000L))

        val scheduledIdSlot = slot<String>()
        val scheduledTriggerSlot = slot<Long>()
        verify(exactly = 1) {
            TimerAlarmHelper.scheduleTimerAlarm(
                context = context,
                timerId = capture(scheduledIdSlot),
                label = "PCR (+5 dk)",
                triggerAtMillis = capture(scheduledTriggerSlot),
                projectId = "proj-9",
                experimentId = "exp-3",
                procedureIndex = 1,
                stepIndex = 2
            )
        }
        assertEquals(snoozed.id, scheduledIdSlot.captured)
        assertEquals(snoozed.endTime, scheduledTriggerSlot.captured)
    }
}
