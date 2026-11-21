package net.sentinelsafeguard.mailapp

import jakarta.mail.MessagingException
import org.eclipse.angus.mail.util.MailConnectException
import net.sentinelsafeguard.mailapp.ui.MailViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException

/**
 * friendlyError (1.0.3): transport failures arrive WRAPPED — the
 * mail stack's connect exception carries the socket failure as
 * its cause and a raw technical string as its message. The
 * mapping must read the whole chain and never hand the user a
 * raw exception string (the 2026-11-21 desktop screenshot showed
 * "Couldn't connect to host, port: …, 993; timeout 20000"
 * verbatim). Server-generated words still pass through: they
 * are refusals the user is meant to read.
 */
class FriendlyErrorTest {

    @Test
    fun connectTimeoutWrappedByTheMailStackReadsAsUnreachable() {
        // The exact shape from the owner's screenshot, built the
        // way Angus's SocketFetcher builds it: a
        // SocketConnectException (holding the socket timeout)
        // wrapped in the MailConnectException the store throws.
        val e = MailConnectException(
            org.eclipse.angus.mail.util.SocketConnectException(
                "Couldn't connect to host, port: mail.sentinelsafeguard.net, 993; timeout 20000",
                SocketTimeoutException("connect timed out"),
                "mail.sentinelsafeguard.net",
                993,
                20000,
            ),
        )
        val out = MailViewModel.friendlyError(e)
        assertEquals(
            "The mail server could not be reached. Check your connection and try again.",
            out,
        )
        assertFalse(out.contains("timeout 20000"))
        assertFalse(out.contains("Couldn't connect"))
    }

    @Test
    fun bareConnectMessageWithoutACauseStillMaps() {
        val e = MessagingException(
            "Couldn't connect to host, port: mail.sentinelsafeguard.net, 993; timeout 20000",
        )
        assertEquals(
            "The mail server could not be reached. Check your connection and try again.",
            MailViewModel.friendlyError(e),
        )
    }

    @Test
    fun connectionRefusedInTheChainMapsToUnreachable() {
        val e = MessagingException("connect failed", ConnectException("Connection refused"))
        assertEquals(
            "The mail server could not be reached. Check your connection and try again.",
            MailViewModel.friendlyError(e),
        )
    }

    @Test
    fun readTimeoutMidSessionKeepsTheTimeoutWording() {
        val e = MessagingException("Read timed out", SocketTimeoutException("Read timed out"))
        assertEquals(
            "The mail server took too long to answer. Try again in a moment.",
            MailViewModel.friendlyError(e),
        )
    }

    @Test
    fun unknownHostInTheChainMapsToUnreachable() {
        val e = MessagingException("resolve failed", UnknownHostException("mail.sentinelsafeguard.net"))
        assertEquals(
            "The mail server could not be reached (no connection, or the server name did not resolve).",
            MailViewModel.friendlyError(e),
        )
    }

    @Test
    fun pinningFailureInTheChainMapsToTheCertificateWording() {
        val e = SSLHandshakeException("handshake failed").apply {
            initCause(
                CertificateException(
                    "Certificate pinning failure: no certificate in the presented chain matches",
                ),
            )
        }
        val out = MailViewModel.friendlyError(e)
        assertEquals(
            "The mail server's security certificate does not match the expected Sentinel Mail anchors. Nothing was sent. This needs attention before mail can be trusted.",
            out,
        )
    }

    @Test
    fun authenticationRefusalStillReadsAsRefused() {
        val e = MessagingException("[AUTHENTICATIONFAILED] Authentication failed.")
        assertEquals(
            "The mail server refused that address or password. Check both and try again.",
            MailViewModel.friendlyError(e),
        )
    }

    @Test
    fun serverWordsStillPassThrough() {
        val e = MessagingException("Mailbox doesn't exist.")
        assertEquals("Mailbox doesn't exist.", MailViewModel.friendlyError(e))
    }

    @Test
    fun blankFailureFallsBackToTheGenericLine() {
        val e = MessagingException()
        assertEquals(
            "Something went wrong talking to the mail server. Try again.",
            MailViewModel.friendlyError(e),
        )
    }
}
