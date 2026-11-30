package net.sentinelsafeguard.mailapp

import net.sentinelsafeguard.mailapp.data.mail.MailSummary
import net.sentinelsafeguard.mailapp.data.mail.NewMailNotice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Notice shaping (1.3.0), shared by the Android IDLE service,
 * the periodic worker's callers, and the desktop tray: singles
 * up to the cap, one summary above it.
 */
class NewMailNoticeTest {

    private fun summary(uid: Long, from: String) = MailSummary(
        uid = uid,
        subject = "Subject $uid",
        from = from,
        to = "skyler@sentinelsafeguard.net",
        dateText = "Mon, Nov 30, 2026 1:00 AM",
        unread = true,
        snippet = "",
        starred = false,
        hasAttachments = false,
        folderName = "INBOX",
        messageId = null,
        inReplyTo = null,
        references = null,
    )

    private val templates = NewMailNotice.Templates(
        summaryTitle = { count -> "$count new messages" },
        summaryBody = { from -> "From $from" },
    )

    @Test
    fun emptyIsNoNotices() {
        assertTrue(NewMailNotice.notices(emptyList(), templates).isEmpty())
    }

    @Test
    fun oneArrivalIsOneNamedNotice() {
        val notices = NewMailNotice.notices(listOf(summary(7L, "Ada")), templates)
        assertEquals(1, notices.size)
        assertEquals("Ada", notices[0].title)
        assertEquals("Subject 7", notices[0].body)
        assertEquals(7L, notices[0].uid)
    }

    @Test
    fun atTheCapStillSingles() {
        val many = (1..NewMailNotice.MAX_INDIVIDUAL).map { summary(it.toLong(), "S$it") }
        val notices = NewMailNotice.notices(many, templates)
        assertEquals(NewMailNotice.MAX_INDIVIDUAL, notices.size)
        assertTrue(notices.all { it.uid != null })
    }

    @Test
    fun aboveTheCapCollapsesToOneSummary() {
        val many = (1..(NewMailNotice.MAX_INDIVIDUAL + 3)).map {
            summary(it.toLong(), "S$it")
        }
        val notices = NewMailNotice.notices(many, templates)
        assertEquals(1, notices.size)
        assertEquals("${many.size} new messages", notices[0].title)
        // The summary names the NEWEST sender (list is newest-first).
        assertEquals("From S1", notices[0].body)
        assertNull(notices[0].uid)
    }
}
