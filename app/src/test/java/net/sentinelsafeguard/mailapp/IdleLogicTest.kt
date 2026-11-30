package net.sentinelsafeguard.mailapp

import net.sentinelsafeguard.mailapp.data.mail.IdleLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The IDLE push decisions (1.3.0): the baseline discipline is
 * the family's one — first sight and UIDVALIDITY changes
 * re-baseline silently, growth is new mail, shrinkage is
 * expunges and announces nothing.
 */
class IdleLogicTest {

    @Test
    fun firstSightRebaselinesSilently() {
        val d = IdleLogic.decide(
            baselineValidity = -1L, baselineMaxUid = 0L,
            validity = 42L, maxUid = 900L,
        )
        assertEquals(IdleLogic.Decision.Rebaseline(42L, 900L), d)
    }

    @Test
    fun validityChangeRebaselinesSilently() {
        val d = IdleLogic.decide(
            baselineValidity = 42L, baselineMaxUid = 900L,
            validity = 43L, maxUid = 5L,
        )
        assertEquals(IdleLogic.Decision.Rebaseline(43L, 5L), d)
    }

    @Test
    fun growthIsNewMailWithTheExactRange() {
        val d = IdleLogic.decide(
            baselineValidity = 42L, baselineMaxUid = 900L,
            validity = 42L, maxUid = 903L,
        )
        assertEquals(IdleLogic.Decision.NewMail(900L, 903L), d)
    }

    @Test
    fun noGrowthIsNothing() {
        assertEquals(
            IdleLogic.Decision.Nothing,
            IdleLogic.decide(42L, 900L, 42L, 900L),
        )
    }

    @Test
    fun shrinkageIsNothingNotNewMail() {
        // Expunges lower the max UID; UIDs are never reused, so
        // a lower max can only be removals.
        assertEquals(
            IdleLogic.Decision.Nothing,
            IdleLogic.decide(42L, 900L, 42L, 850L),
        )
    }

    @Test
    fun shouldRunNeedsAccountPushAndNotifications() {
        assertTrue(IdleLogic.shouldRun(true, pushEnabled = true, notificationsEnabled = true))
        assertFalse(IdleLogic.shouldRun(false, pushEnabled = true, notificationsEnabled = true))
        assertFalse(IdleLogic.shouldRun(true, pushEnabled = false, notificationsEnabled = true))
        assertFalse(IdleLogic.shouldRun(true, pushEnabled = true, notificationsEnabled = false))
    }

    @Test
    fun backoffDoublesToACeiling() {
        assertEquals(5_000L, IdleLogic.backoffMs(0))
        assertEquals(10_000L, IdleLogic.backoffMs(1))
        assertEquals(20_000L, IdleLogic.backoffMs(2))
        assertEquals(120_000L, IdleLogic.backoffMs(5))
        assertEquals(120_000L, IdleLogic.backoffMs(50))
    }
}
