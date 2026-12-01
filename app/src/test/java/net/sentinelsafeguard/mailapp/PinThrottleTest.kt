package net.sentinelsafeguard.mailapp

import net.sentinelsafeguard.mailapp.data.PinThrottle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The 1.3.1 PIN throttle: five free failures, a 30 s first
 *  lockout, doubling to the 900 s cap, no extension during a
 *  lockout, full reset on success. */
class PinThrottleTest {

    private val t0 = 1_700_000_000_000L

    private fun fail(
        state: PinThrottle.State,
        times: Int,
        nowMs: Long,
    ): PinThrottle.State {
        var s = state
        repeat(times) { s = PinThrottle.onFailure(s, nowMs) }
        return s
    }

    @Test
    fun firstFourFailuresAreFree() {
        val s = fail(PinThrottle.State(), 4, t0)
        assertEquals(4, s.failCount)
        assertFalse(PinThrottle.isLocked(s, t0))
        assertEquals(0L, PinThrottle.retryAfterMs(s, t0))
    }

    @Test
    fun fifthFailureLocksForThirtySeconds() {
        val s = fail(PinThrottle.State(), 5, t0)
        assertTrue(PinThrottle.isLocked(s, t0))
        assertEquals(30_000L, PinThrottle.retryAfterMs(s, t0))
        assertEquals(1L, PinThrottle.retryAfterMs(s, t0 + 29_999L))
        assertEquals(0L, PinThrottle.retryAfterMs(s, t0 + 30_000L))
        assertFalse(PinThrottle.isLocked(s, t0 + 30_000L))
    }

    @Test
    fun lockoutNeverExtends() {
        val locked = fail(PinThrottle.State(), 5, t0)
        val poked = PinThrottle.onFailure(locked, t0 + 10_000L)
        assertEquals(locked, poked)
    }

    @Test
    fun lockoutsDoubleEachRound() {
        var s = fail(PinThrottle.State(), 5, t0) // round 1: 30 s
        assertEquals(30_000L, PinThrottle.lockoutDurationMs(0))
        assertEquals(60_000L, PinThrottle.lockoutDurationMs(1))
        assertEquals(120_000L, PinThrottle.lockoutDurationMs(2))
        val t1 = t0 + 30_000L // first lockout expired
        s = fail(s, 5, t1) // round 2
        assertEquals(60_000L, PinThrottle.retryAfterMs(s, t1))
        val t2 = t1 + 60_000L
        s = fail(s, 5, t2) // round 3
        assertEquals(120_000L, PinThrottle.retryAfterMs(s, t2))
    }

    @Test
    fun lockoutCapsAtFifteenMinutes() {
        assertEquals(900_000L, PinThrottle.lockoutDurationMs(5))
        assertEquals(900_000L, PinThrottle.lockoutDurationMs(6))
        assertEquals(900_000L, PinThrottle.lockoutDurationMs(30))
    }

    @Test
    fun successResetsCountAndLevel() {
        val s = fail(PinThrottle.State(), 5, t0)
        val reset = PinThrottle.onSuccess(s)
        assertEquals(PinThrottle.State(), reset)
        // And the next lockout starts back at 30 s.
        val again = fail(reset, 5, t0)
        assertEquals(30_000L, PinThrottle.retryAfterMs(again, t0))
    }
}
