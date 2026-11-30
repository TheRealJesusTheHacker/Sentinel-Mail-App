package net.sentinelsafeguard.mailapp.data.mail

/**
 * The pure decisions behind IMAP IDLE push (1.3.0 / desktop
 * 1.1.0), split from the watcher so the JVM suite can pin them:
 *
 * - Whether the push watcher should be running at all (the
 *   Android foreground service's gate — the desktop checker
 *   consults the same rule minus the service mechanics).
 * - What an observed inbox state means against the recorded
 *   baseline — the SAME baseline discipline the periodic check
 *   and the in-app seen-marker already share
 *   (SettingsStoreApi.lastSeenInboxUid /
 *   lastSeenInboxUidValidity): first sight and UIDVALIDITY
 *   changes re-baseline SILENTLY (the mail is not new, the
 *   mailbox just moved); a higher max UID at the same validity
 *   is new mail; anything else is nothing.
 * - How long to wait before reconnecting after a failure, so a
 *   sick server or a dead network is met with patience, not a
 *   battery-burning spin.
 */
object IdleLogic {

    /** Above this many arrivals in one wake, the caller still
     *  fetches them all for the in-app refresh but the notice
     *  layer collapses them into one summary (NewMailNotice). */
    const val MAX_FETCH_PER_WAKE = 25

    sealed interface Decision {
        /** First sight, or the folder's UIDVALIDITY changed:
         *  adopt (validity, maxUid) as the new baseline and
         *  announce nothing. */
        data class Rebaseline(val validity: Long, val maxUid: Long) : Decision

        /** New mail: UIDs in (fromUidExclusive, maxUid] exist to
         *  be fetched and announced; the baseline then advances
         *  to maxUid. */
        data class NewMail(val fromUidExclusive: Long, val maxUid: Long) : Decision

        /** Nothing to announce (no growth, or the folder shrank
         *  by expunges — UIDs are never reused, so a lower max
         *  can only be removals). The baseline stays. */
        data object Nothing : Decision
    }

    fun decide(
        baselineValidity: Long,
        baselineMaxUid: Long,
        validity: Long,
        maxUid: Long,
    ): Decision = when {
        baselineValidity < 0L || baselineValidity != validity ->
            Decision.Rebaseline(validity, maxUid)
        maxUid > baselineMaxUid ->
            Decision.NewMail(baselineMaxUid, maxUid)
        else -> Decision.Nothing
    }

    /** The Android foreground-service gate, and the desktop
     *  checker's IDLE gate: push runs only for a signed-in
     *  account that wants instant announcements AND has
     *  notifications on — with notifications off there is nothing
     *  for push to do, and holding a connection open for nothing
     *  would be battery spent on a lie. The periodic check
     *  remains the fallback either way. */
    fun shouldRun(
        hasAccount: Boolean,
        pushEnabled: Boolean,
        notificationsEnabled: Boolean,
    ): Boolean = hasAccount && pushEnabled && notificationsEnabled

    /** Reconnect backoff: 5s doubling to a 2-minute ceiling. */
    fun backoffMs(consecutiveFailures: Int): Long {
        val steps = consecutiveFailures.coerceIn(0, 10)
        return minOf(5_000L shl steps, 120_000L)
    }
}
