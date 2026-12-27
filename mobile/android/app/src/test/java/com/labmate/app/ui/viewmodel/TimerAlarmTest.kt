package com.labmate.app.ui.viewmodel

import com.labmate.app.logic.receiver.TimerAlarmHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class TimerAlarmTest {

    @Test
    fun `timers with identical end times still get distinct alarm request codes`() {
        val sharedEndTime = System.currentTimeMillis() + 300_000L
        val timerId1 = "${sharedEndTime}-a"
        val timerId2 = "${sharedEndTime}-b"

        val legacyCollision = sharedEndTime.toInt() == sharedEndTime.toInt()
        val timer1RequestCode = LabMateViewModel.timerAlarmRequestCode(timerId1)
        val timer2RequestCode = LabMateViewModel.timerAlarmRequestCode(timerId2)

        assert(legacyCollision)
        assertNotEquals(timer1RequestCode, timer2RequestCode)
    }

    @Test
    fun `TimerAlarmHelper timerAlarmRequestCode is deterministic and distinct across timer ids`() {
        val ids = listOf(
            "1700000000000-a1b2c3",
            "1700000000000-d4e5f6",
            "1700000300000-a1b2c3",
            "timer-incubation-1",
            "timer-incubation-2"
        )

        val codes = ids.map { TimerAlarmHelper.timerAlarmRequestCode(it) }
        assertEquals(ids.size, codes.toSet().size)
        ids.forEach { id ->
            assertEquals(
                TimerAlarmHelper.timerAlarmRequestCode(id),
                LabMateViewModel.timerAlarmRequestCode(id)
            )
        }
    }
}
