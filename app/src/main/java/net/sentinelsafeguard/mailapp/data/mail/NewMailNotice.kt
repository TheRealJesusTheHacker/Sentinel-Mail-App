package net.sentinelsafeguard.mailapp.data.mail

/**
 * What a new-mail announcement says — one pure decision shared by
 * the Android Notifier (system notifications from the IDLE
 * service and the periodic worker) and the desktop tray
 * notifier, so both platforms announce the same way:
 *
 * - exactly one arrival → one notice naming the sender and the
 *   subject, carrying that message's UID (a tap opens it);
 * - a few arrivals → one notice each, same shape;
 * - a flood → ONE summary notice (count + the newest sender),
 *   because a notification shade with 25 entries announces
 *   nothing but noise.
 *
 * The strings arrive as templates from the platform (Android
 * resources / desktop string table), already localized; this
 * object only decides shape. [Notice.uid] is null on the summary
 * — a tap on it opens the folder, not a message.
 */
object NewMailNotice {

    /** More arrivals than this in one wake collapse to a summary. */
    const val MAX_INDIVIDUAL = 5

    data class Notice(
        val title: String,
        val body: String,
        val uid: Long?,
    )

    /** Localized templates the platforms supply. [singleTitle] is
     *  the sender line itself (no formatting needed);
     *  [summaryTitle] takes the count; [summaryBody] takes the
     *  newest sender. */
    class Templates(
        val summaryTitle: (Int) -> String,
        val summaryBody: (String) -> String,
    )

    fun notices(newSummaries: List<MailSummary>, templates: Templates): List<Notice> {
        if (newSummaries.isEmpty()) return emptyList()
        if (newSummaries.size > MAX_INDIVIDUAL) {
            val newest = newSummaries.first()
            return listOf(
                Notice(
                    title = templates.summaryTitle(newSummaries.size),
                    body = templates.summaryBody(newest.from),
                    uid = null,
                ),
            )
        }
        return newSummaries.map { summary ->
            Notice(
                title = summary.from,
                body = summary.subject,
                uid = summary.uid,
            )
        }
    }
}
