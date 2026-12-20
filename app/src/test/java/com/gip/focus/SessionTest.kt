package com.gip.focus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SessionTest {
    private val start = Now(elapsed = 1_000, wall = 1_000_000, bootCount = 5)
    private val session = Session.start(Mode.ALLOW_ONLY, setOf("a"), 600_000, start)

    @Test fun `counts down`() =
        assertEquals(599_000L, session.remainingMs(start.copy(elapsed = 2_000)))

    @Test fun `changing the date does not end it`() =
        assertEquals(600_000L, session.remainingMs(start.copy(wall = 99_000_000)))

    @Test fun `continues after a reboot`() {
        val rebooted = Now(elapsed = 50, wall = 1_100_000, bootCount = 6)
        assertEquals(500_000L, session.remainingMs(rebooted))
        assertEquals(499_000L, session.rebasedTo(rebooted).remainingMs(rebooted.copy(elapsed = 1_050)))
    }

    @Test fun `never exceeds its length`() =
        assertEquals(600_000L, session.remainingMs(Now(0, 0, 6)))

    @Test fun `early exit needs the full wait`() {
        assertNull(session.exitWaitMs(start))
        val leaving = session.requestExit(start)
        assertEquals(60_000L, leaving.exitWaitMs(start))
        assertEquals(0L, leaving.exitWaitMs(start.copy(elapsed = 61_000)))
        assertNull(leaving.cancelExit().exitWaitMs(start))
    }

    @Test fun `formats time`() {
        assertEquals("00:59", formatTime(58_001))
        assertEquals("1:00:00", formatTime(3_600_000))
    }
}
