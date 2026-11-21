package net.sentinelsafeguard.mailapp.ui

/**
 * The lock screen's biometric decisions, pure (1.2.4): the
 * estate's automatic-prompt standard. When the lock screen
 * appears and the device can authenticate, the system prompt
 * is shown at once — there is no "unlock with biometrics"
 * button to press first (the 1.0.0–1.2.3 flow). Dismissing
 * the prompt leaves the app PIN as the way in.
 *
 * The two anti-brick rules are the pre-1.2.4 ones, unchanged:
 * a lock with no PIN set must never strand its owner, so when
 * there is no PIN, unavailable biometrics — or a dismissed
 * prompt — let the owner in rather than bricking the mailbox
 * behind a lock with no key. (Since 1.1.0 the lock can only
 * be armed with a PIN set, so the no-PIN branches are
 * legacy-state defense, kept deliberately.)
 */
object BiometricUnlockLogic {

    /** Whether the device can authenticate right now —
     *  BiometricManager's verdict, mapped by the platform
     *  seam so this object stays Android-free. */
    enum class Availability { READY, NOT_READY }

    enum class Decision { SHOW_PROMPT, UNLOCK, SHOW_UNAVAILABLE, NOTHING }

    /** The lock screen has just appeared: prompt at once when
     *  the device is ready; with a PIN set but biometrics not
     *  ready, say so and leave the PIN field as the way in;
     *  with no PIN, the anti-brick rule lets the owner in. */
    fun onLockShown(availability: Availability, hasPin: Boolean): Decision = when {
        availability == Availability.READY -> Decision.SHOW_PROMPT
        !hasPin -> Decision.UNLOCK
        else -> Decision.SHOW_UNAVAILABLE
    }

    /** The prompt was dismissed without authenticating (the
     *  user canceled it or chose the negative button): with a
     *  PIN set, do nothing — the PIN field is right there. With
     *  no PIN there is no other credential, so the anti-brick
     *  rule lets the owner in. */
    fun onPromptDismissed(hasPin: Boolean): Decision =
        if (hasPin) Decision.NOTHING else Decision.UNLOCK
}
