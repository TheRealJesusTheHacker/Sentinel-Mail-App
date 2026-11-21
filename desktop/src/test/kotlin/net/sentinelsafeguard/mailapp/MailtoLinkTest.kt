package net.sentinelsafeguard.mailapp

import net.sentinelsafeguard.mailapp.desktop.MailtoLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The desktop mailto: parser (1.0.3) — RFC 6068 shapes the
 * Windows shell can hand the registered app, including the
 * percent-decoding rules and the not-a-link cases.
 */
class MailtoLinkTest {

    @Test
    fun plainAddressOpensComposeToThatAddress() {
        val model = MailtoLink.parse("mailto:someone@example.com")
        assertEquals("someone@example.com", model?.to)
        assertEquals("", model?.subject)
        assertEquals("", model?.body)
    }

    @Test
    fun fullLinkDecodesEveryField() {
        val model = MailtoLink.parse(
            "mailto:skyler@sentinelsafeguard.net?subject=Hello%20there&body=Line%20one%0ALine%20two&cc=omid%40example.com",
        )
        assertEquals("skyler@sentinelsafeguard.net", model?.to)
        assertEquals("Hello there", model?.subject)
        assertEquals("Line one\nLine two", model?.body)
        assertEquals("omid@example.com", model?.cc)
    }

    @Test
    fun addressInQueryMergesWithAddressPart() {
        val model = MailtoLink.parse("mailto:?to=a%40example.com&subject=Hi")
        assertEquals("a@example.com", model?.to)
        assertEquals("Hi", model?.subject)
    }

    @Test
    fun literalPlusIsNotASpace() {
        val model = MailtoLink.parse("mailto:a+b@example.com?subject=One+Two")
        assertEquals("a+b@example.com", model?.to)
        assertEquals("One+Two", model?.subject)
    }

    @Test
    fun schemeIsCaseInsensitive() {
        val model = MailtoLink.parse("MAILTO:someone@example.com")
        assertEquals("someone@example.com", model?.to)
    }

    @Test
    fun nonMailtoArgumentsParseToNull() {
        assertNull(MailtoLink.parse(null))
        assertNull(MailtoLink.parse(""))
        assertNull(MailtoLink.parse("https://example.com"))
        assertNull(MailtoLink.parse("--some-flag"))
    }

    @Test
    fun firstMailtoArgumentFindsTheLinkAmongFlags() {
        val model = MailtoLink.firstMailtoArgument(
            arrayOf("--flag", "mailto:x@example.com", "other"),
        )
        assertEquals("x@example.com", model?.to)
    }
}
