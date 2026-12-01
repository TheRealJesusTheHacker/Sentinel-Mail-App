package net.sentinelsafeguard.mailapp

import net.sentinelsafeguard.mailapp.ui.BiometricUnlockLogic
import net.sentinelsafeguard.mailapp.ui.BiometricUnlockLogic.Availability
import net.sentinelsafeguard.mailapp.ui.BiometricUnlockLogic.Decision
import org.junit.Assert.assertEquals
import org.junit.Test

/** The lock screen's automatic biometric prompt (1.2.4) and
 *  its 1.3.1 cryptographic turn: the prompt fires on appearance
 *  only when a Keystore wrap actually exists to unwrap —
 *  dismissal falls back to the PIN, a PIN-less lock enrols
 *  nothing and never bricks, and with no wrap yet the PIN
 *  comes first and enrols the wrap on success. */
class BiometricUnlockLogicTest {

    @Test
    fun wrapReadyAndDeviceReadyPromptsAtOnce() {
        assertEquals(
            Decision.SHOW_PROMPT,
            BiometricUnlockLogic.onLockShown(
                Availability.READY, hasPin = true, wrapReady = true,
            ),
        )
        assertEquals(
            Decision.SHOW_PROMPT,
            BiometricUnlockLogic.onLockShown(
                Availability.READY, hasPin = false, wrapReady = true,
            ),
        )
    }

    @Test
    fun noWrapYetMeansPinFirst() {
        assertEquals(
            Decision.NOTHING,
            BiometricUnlockLogic.onLockShown(
                Availability.READY, hasPin = true, wrapReady = false,
            ),
        )
        assertEquals(
            Decision.NOTHING,
            BiometricUnlockLogic.onLockShown(
                Availability.NOT_READY, hasPin = true, wrapReady = false,
            ),
        )
    }

    @Test
    fun unavailableBiometricsWithWrapFallBackToPin() {
        assertEquals(
            Decision.SHOW_UNAVAILABLE,
            BiometricUnlockLogic.onLockShown(
                Availability.NOT_READY, hasPin = true, wrapReady = true,
            ),
        )
    }

    @Test
    fun unavailableBiometricsWithoutPinNeverBrick() {
        assertEquals(
            Decision.UNLOCK,
            BiometricUnlockLogic.onLockShown(
                Availability.NOT_READY, hasPin = false, wrapReady = true,
            ),
        )
        assertEquals(
            Decision.UNLOCK,
            BiometricUnlockLogic.onLockShown(
                Availability.NOT_READY, hasPin = false, wrapReady = false,
            ),
        )
        assertEquals(
            Decision.UNLOCK,
            BiometricUnlockLogic.onLockShown(
                Availability.READY, hasPin = false, wrapReady = false,
            ),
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
