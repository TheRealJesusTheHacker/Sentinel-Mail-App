package net.sentinelsafeguard.mailapp

import net.sentinelsafeguard.mailapp.data.mail.MailRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from the Command App's MailRulesTest and extended for
 * the dedicated app's folder roles and targets. */
class MailRulesTest {

    @Test
    fun sharedFolderSendsAsSentinel() {
        assertEquals(
            "sentinel@sentinelsafeguard.net",
            MailRules.identityForFolder("Shared.sentinel.INBOX"),
        )
        assertEquals(
            "sentinel@sentinelsafeguard.net",
            MailRules.identityForFolder("Shared.sentinel.Sent"),
        )
        assertTrue(MailRules.isSharedFolder("Shared.sentinel"))
    }

    @Test
    fun personalFolderSendsAsAccount() {
        assertEquals(
            "skyler@sentinelsafeguard.net",
            MailRules.identityForFolder("INBOX"),
        )
        assertEquals(
            "skyler@sentinelsafeguard.net",
            MailRules.identityForFolder("Archive"),
        )
        assertFalse(MailRules.isSharedFolder("INBOX"))
        assertFalse(MailRules.isSharedFolder("Shared.other.INBOX"))
    }

    @Test
    fun theSharedAccountSendsAsItself() {
        assertEquals(
            "sentinel@sentinelsafeguard.net",
            MailRules.identityForFolder(
                "Shared.sentinel.INBOX",
                "sentinel@sentinelsafeguard.net",
            ),
        )
        assertEquals(
            "sentinel@sentinelsafeguard.net",
            MailRules.identityForFolder("INBOX", "sentinel@sentinelsafeguard.net"),
        )
    }

    @Test
    fun fixedTargets() {
        assertEquals("Archive", MailRules.archiveTarget())
        assertEquals("Trash", MailRules.trashTarget())
        assertEquals("Sent", MailRules.sentTarget())
        assertEquals("Drafts", MailRules.draftsTarget())
    }

    @Test
    fun folderRoles() {
        assertEquals(MailRules.Role.INBOX, MailRules.roleOf("INBOX"))
        assertEquals(MailRules.Role.INBOX, MailRules.roleOf("Shared.sentinel.INBOX"))
        assertEquals(MailRules.Role.SENT, MailRules.roleOf("Sent"))
        assertEquals(MailRules.Role.SENT, MailRules.roleOf("Sent Items"))
        assertEquals(MailRules.Role.DRAFTS, MailRules.roleOf("Drafts"))
        assertEquals(MailRules.Role.ARCHIVE, MailRules.roleOf("Archive"))
        assertEquals(MailRules.Role.TRASH, MailRules.roleOf("Trash"))
        assertEquals(MailRules.Role.TRASH, MailRules.roleOf("Deleted Items"))
        assertEquals(MailRules.Role.JUNK, MailRules.roleOf("Junk"))
        assertEquals(MailRules.Role.JUNK, MailRules.roleOf("Spam"))
        assertEquals(MailRules.Role.OTHER, MailRules.roleOf("Clients.2026"))
    }

    @Test
    fun treeOrderPutsWorkingFoldersFirst() {
        val sorted = listOf("Clients.2026", "Trash", "INBOX", "Junk", "Sent", "Archive", "Drafts")
            .sortedBy { MailRules.sortKey(it) }
        assertEquals(
            listOf("INBOX", "Sent", "Drafts", "Archive", "Junk", "Trash", "Clients.2026"),
            sorted,
        )
    }

    @Test
    fun deleteIsPermanentOnlyInTrash() {
        assertTrue(MailRules.deleteIsPermanent("Trash"))
        assertTrue(MailRules.deleteIsPermanent("Deleted Items"))
        assertFalse(MailRules.deleteIsPermanent("INBOX"))
        assertFalse(MailRules.deleteIsPermanent("Archive"))
    }

    @Test
    fun draftsMembershipIsTheDraftSignal() {
        assertTrue(MailRules.isDraftsFolder("Drafts"))
        assertFalse(MailRules.isDraftsFolder("INBOX"))
        assertFalse(MailRules.isDraftsFolder("Sent"))
    }

    // ---- display labels (1.3.0 identity rule) ----
    // Every row must say whose and which mailbox it is: shared
    // folders carry their owner, top-level working folders read
    // as their role, and a role folder nested under a parent
    // keeps the parent in its label — two different mailboxes
    // can never render as the same bare word.

    @Test
    fun topLevelWorkingFoldersReadAsTheirRole() {
        assertEquals("Inbox", MailRules.displayName("INBOX"))
        assertEquals("Sent", MailRules.displayName("INBOX.Sent"))
        assertEquals("Drafts", MailRules.displayName("INBOX.Drafts"))
        assertEquals("Archive", MailRules.displayName("Archive"))
        assertEquals("Trash", MailRules.displayName("INBOX.Trash"))
    }

    @Test
    fun nestedRoleFoldersKeepTheirParent() {
        assertEquals("Work / Archive", MailRules.displayName("INBOX.Work.Archive"))
        assertEquals("Projects / Inbox", MailRules.displayName("INBOX.Projects.Inbox"))
        assertEquals(
            "Clients / 2026 / Sent",
            MailRules.displayName("INBOX.Clients.2026.Sent"),
        )
    }

    @Test
    fun noTwoDifferentMailboxesShareALabel() {
        val names = listOf(
            "INBOX", "INBOX.Sent", "INBOX.Work.Archive", "Archive",
            "INBOX.Projects.Inbox", "INBOX.Projects.Sent",
            "Shared.sentinel.INBOX", "Shared.sentinel.Archive",
        )
        val labels = names.map { MailRules.displayName(it) }
        assertEquals(names.size, labels.distinct().size)
    }

    @Test
    fun sharedFoldersCarryTheirOwner() {
        assertEquals("Sentinel · Inbox", MailRules.displayName("Shared.sentinel.INBOX"))
        assertEquals(
            "Sentinel · Ticket Intake",
            MailRules.displayName("Shared.sentinel.TicketIntake"),
        )
    }
}
