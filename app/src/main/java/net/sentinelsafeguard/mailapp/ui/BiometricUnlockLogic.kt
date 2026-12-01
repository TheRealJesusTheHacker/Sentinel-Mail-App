package net.sentinelsafeguard.mailapp.ui

/**
 * The lock screen's biometric decisions, pure (1.2.4; the
 * wrap-ready dimension added 1.3.1): the estate's
 * automatic-prompt standard. When the lock screen appears and
 * the device can authenticate, the system prompt is shown at
 * once — there is no "unlock with biometrics" button to press
 * first (the 1.0.0–1.2.3 flow). Dismissing the prompt leaves
 * the app PIN as the way in.
 *
 * Since 1.3.1 the prompt is cryptographic (audit E4 M-H2):
 * it fires only when a biometric wrap actually exists
 * ([wrapReady] — a Keystore-wrapped lock secret whose unwrap
 * is verified before the app opens; see BiometricKeyVault).
 * With no wrap yet, the PIN comes first and a successful PIN
 * unlock offers the one-time enrolment prompt that creates
 * the wrap. A prompt that merely flips UI state no longer
 * exists in this app.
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
     *  BiometricManager's verdict (BIOMETRIC_STRONG only since
     *  1.3.1), mapped by the platform seam so this object stays
     *  Android-free. */
    enum class Availability { READY, NOT_READY }

    enum class Decision { SHOW_PROMPT, UNLOCK, SHOW_UNAVAILABLE, NOTHING }

    /** The lock screen has just appeared.
     *
     *  - Wrap ready + device ready → prompt at once (the
     *    CryptoObject unwrap decides).
     *  - Wrap ready + device not ready → the PIN is the way in;
     *    with no PIN (a state that should not exist — a wrap is
     *    only created after a PIN unlock) the anti-brick rule
     *    lets the owner in.
     *  - No wrap yet → no prompt: the PIN comes first and
     *    enrols the wrap on success. With no PIN either, the
     *    anti-brick rule lets the owner in. */
    fun onLockShown(
        availability: Availability,
        hasPin: Boolean,
        wrapReady: Boolean,
    ): Decision = when {
        wrapReady && availability == Availability.READY -> Decision.SHOW_PROMPT
        !hasPin -> Decision.UNLOCK
        availability == Availability.NOT_READY && wrapReady ->
            Decision.SHOW_UNAVAILABLE
        else -> Decision.NOTHING
    }

    /** The prompt was dismissed without authenticating (the
     *  user canceled it or chose the negative button): with a
     *  PIN set, do nothing — the PIN field is right there. With
     *  no PIN there is no other credential, so the anti-brick
     *  rule lets the owner in. */
    fun onPromptDismissed(hasPin: Boolean): Decision =
        if (hasPin) Decision.NOTHING else Decision.UNLOCK
}
