package net.sentinelsafeguard.mailapp.data

/**
 * PIN attempt throttling (1.3.1, audit E4 M-H1 fix). Pure
 * logic; the stores persist [State] in the secure store so a
 * lockout survives restarts — before this, a 4-digit PIN could
 * be brute-forced with zero resistance, online and offline.
 *
 * The schedule:
 * - Failures 1–4 are free.
 * - The 5th consecutive failure starts a 30 s lockout.
 * - Each further lockout doubles: 30 → 60 → 120 → 240 → 480,
 *   capped at 900 s (15 min). A lockout round begins with a
 *   fresh set of free failures once the previous one expires.
 * - During a lockout the PIN is not even checked — the correct
 *   PIN waits too — and further attempts never extend it.
 * - A successful unlock resets the count and the level.
 */
object PinThrottle {

    data class State(
        val failCount: Int = 0,
        val lockoutLevel: Int = 0,
        val lockoutUntilMs: Long = 0L,
    )

    const val FREE_FAILURES = 5
    const val BASE_LOCKOUT_MS = 30_000L
    const val MAX_LOCKOUT_MS = 900_000L

    fun retryAfterMs(state: State, nowMs: Long): Long =
        maxOf(0L, state.lockoutUntilMs - nowMs)

    fun isLocked(state: State, nowMs: Long): Boolean =
        retryAfterMs(state, nowMs) > 0L

    /** The lockout a round at [level] imposes (level 0 = the
     *  first lockout): doubling from 30 s, capped at 900 s. */
    fun lockoutDurationMs(level: Int): Long {
        var d = BASE_LOCKOUT_MS
        repeat(level.coerceAtLeast(0)) {
            d = minOf(d * 2, MAX_LOCKOUT_MS)
        }
        return d
    }

    /** Record one failed attempt. A failure during an active
     *  lockout changes nothing (the lockout never extends). */
    fun onFailure(state: State, nowMs: Long): State {
        if (isLocked(state, nowMs)) return state
        val fails = state.failCount + 1
        return if (fails >= FREE_FAILURES) {
            State(
                failCount = 0,
                lockoutLevel = state.lockoutLevel + 1,
                lockoutUntilMs = nowMs + lockoutDurationMs(state.lockoutLevel),
            )
        } else {
            state.copy(failCount = fails)
        }
    }

    /** A successful unlock clears the slate entirely. */
    fun onSuccess(state: State): State = State()
}
