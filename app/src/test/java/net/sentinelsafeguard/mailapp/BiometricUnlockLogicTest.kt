package net.sentinelsafeguard.mailapp

import net.sentinelsafeguard.mailapp.ui.BiometricUnlockLogic
import net.sentinelsafeguard.mailapp.ui.BiometricUnlockLogic.Availability
import net.sentinelsafeguard.mailapp.ui.BiometricUnlockLogic.Decision
import org.junit.Assert.assertEquals
import org.junit.Test

/** The lock screen's automatic biometric prompt (1.2.4): the
 * prompt fires on appearance whenever the device is ready,
 * dismissal falls back to the PIN, and the anti-brick rules
 * keep a PIN-less lock from stranding its owner. */
class BiometricUnlockLogicTest {

    @Test
    fun readyDevicePromptsAtOnce() {
        assertEquals(
            Decision.SHOW_PROMPT,
            BiometricUnlockLogic.onLockShown(Availability.READY, hasPin = true),
        )
        assertEquals(
            Decision.SHOW_PROMPT,
            BiometricUnlockLogic.onLockShown(Availability.READY, hasPin = false),
        )
    }

    @Test
    fun unavailableBiometricsFallBackToPin() {
        assertEquals(
            Decision.SHOW_UNAVAILABLE,
            BiometricUnlockLogic.onLockShown(Availability.NOT_READY, hasPin = true),
        )
    }

    @Test
    fun unavailableBiometricsWithoutPinNeverBrick() {
        assertEquals(
            Decision.UNLOCK,
            BiometricUnlockLogic.onLockShown(Availability.NOT_READY, hasPin = false),
        )
    }

    @Test
    fun dismissedPromptLeavesPinAsTheWayIn() {
        assertEquals(
            Decision.NOTHING,
            BiometricUnlockLogic.onPromptDismissed(hasPin = true),
        )
    }

    @Test
    fun dismissedPromptWithoutPinNeverBricks() {
        assertEquals(
            Decision.UNLOCK,
            BiometricUnlockLogic.onPromptDismissed(hasPin = false),
        )
    }
}
