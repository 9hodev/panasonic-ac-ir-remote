package com.panasonicremote

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteStateTest {
    private fun at(h: Int, m: Int, s: Int = 0, day: Int = 10) = LocalDateTime.of(2026, 1, day, h, m, s)
    private val on = RemoteState(power = true)

    @Test fun `30 minutes from 0440 is 0510 and goes out with the phone clock`() {
        val now = at(4, 40, 30)
        val s = on.startCountdown(now, 30)
        assertEquals(at(5, 10), s.countdownEnd)
        val c = s.toCommand(now, powerPressed = false)
        assertEquals(4 * 60 + 40, c.clock)
        assertEquals(5 * 60 + 10, c.offTimer)
        assertNull(c.onTimer)
    }

    @Test fun `countdown wraps past midnight`() {
        val s = on.startCountdown(at(23, 30), 120)
        assertEquals(at(1, 30, day = 11), s.countdownEnd)
        assertEquals(90, s.toCommand(at(23, 30), false).offTimer)
    }

    @Test fun `target is the nearest ten minutes or exact`() {
        assertEquals(at(5, 10), Timers.target(at(4, 44), 30, exact = false))
        assertEquals(at(5, 20), Timers.target(at(4, 45), 30, exact = false))
        assertEquals(at(5, 15), Timers.target(at(4, 45), 30, exact = true))
        assertEquals(at(0, 0, day = 11), Timers.target(at(23, 26), 30, exact = false))
    }

    @Test fun `target is always in the future and within 5 minutes of the request`() {
        for (m in 0 until 1440) for (d in listOf(10, 30, 60, 90, 1430)) {
            val now = at(0, 0).plusMinutes(m.toLong()).plusSeconds(59)
            val t = Timers.target(now, d, exact = false)
            assertTrue(t.isAfter(now))
            assertEquals(0, t.minute % 10)
            val error = java.time.Duration.between(now.withSecond(0), t).toMinutes() - d
            assertTrue("error $error", error in -5..5)
        }
    }

    @Test fun `later commands keep the same off time but a fresh clock`() {
        val s = on.startCountdown(at(4, 40), 60).copy(temperature = 22)
        val c = s.toCommand(at(5, 3), false)
        assertEquals(5 * 60 + 3, c.clock)
        assertEquals(5 * 60 + 40, c.offTimer)
    }

    @Test fun `countdown turns the unit on except on toggle-power models`() {
        assertTrue(RemoteState().startCountdown(at(4, 40), 30).power)
        val ckp = RemoteState(variant = ProtocolVariant.CKP).startCountdown(at(4, 40), 30)
        assertFalse(ckp.power)
        assertFalse(ckp.toCommand(at(4, 40), powerPressed = false).powerBit)
        assertTrue(ckp.toCommand(at(4, 40), powerPressed = true).powerBit)
    }

    @Test fun `finished countdown marks the unit off and is not sent again`() {
        val s = on.copy(syncedAt = at(4, 40)).startCountdown(at(4, 40), 30)
        assertTrue(s.reconcile(at(5, 9, 59)).power)
        val done = s.reconcile(at(5, 10))
        assertFalse(done.power)
        assertNull(done.countdownEnd)
        assertNull(done.toCommand(at(5, 10), false).offTimer)
    }

    @Test fun `power off cancels the countdown`() {
        assertNull(on.startCountdown(at(4, 40), 30).togglePower().countdownEnd)
    }

    @Test fun `schedule is sent only when enabled and yields to a countdown`() {
        val s = on.copy(schedule = Schedule(true, on = 360, off = 1320))
        val c = s.toCommand(at(12, 0), false)
        assertEquals(360, c.onTimer)
        assertEquals(1320, c.offTimer)
        val counting = s.startCountdown(at(12, 0), 60).toCommand(at(12, 0), false)
        assertEquals(360, counting.onTimer)
        assertEquals(780, counting.offTimer)
        val disabled = s.copy(schedule = s.schedule.copy(enabled = false)).toCommand(at(12, 0), false)
        assertNull(disabled.onTimer)
        assertNull(disabled.offTimer)
    }

    @Test fun `scheduled events that fired while the app was closed are applied`() {
        val s = RemoteState(syncedAt = at(22, 0), schedule = Schedule(true, on = 360, off = 480))
        assertFalse(s.reconcile(at(5, 59, day = 11)).power)
        assertTrue(s.reconcile(at(6, 30, day = 11)).power)
        assertFalse(s.reconcile(at(9, 0, day = 11)).power)
    }

    @Test fun `sleep countdown then morning on timer leaves the unit on`() {
        val s = on.copy(syncedAt = at(23, 0), schedule = Schedule(true, on = 360))
            .startCountdown(at(23, 0), 120)
        assertFalse(s.reconcile(at(2, 0, day = 11)).power)
        assertTrue(s.reconcile(at(7, 0, day = 11)).power)
    }

    @Test fun `clock moving backwards does not fire timers`() {
        val s = on.copy(syncedAt = at(12, 0), schedule = Schedule(true, off = 600))
        assertTrue(s.reconcile(at(11, 0)).power)
    }

    @Test fun `snapping and formatting`() {
        assertEquals(0, Timers.snap(23 * 60 + 57, exact = false))
        assertEquals(23 * 60 + 57, Timers.snap(23 * 60 + 57, exact = true))
        assertEquals("05:10", Timers.formatTime(310))
        assertEquals("30m", Timers.formatDuration(30))
        assertEquals("1h 30m", Timers.formatDuration(90))
        assertEquals("2h", Timers.formatDuration(120))
        assertEquals(30, Timers.minutesLeft(at(4, 40), at(5, 10)))
        assertEquals(1, Timers.minutesLeft(at(5, 9, 59), at(5, 10)))
    }
}
