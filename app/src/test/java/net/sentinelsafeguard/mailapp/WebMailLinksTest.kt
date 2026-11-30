package net.sentinelsafeguard.mailapp

import net.sentinelsafeguard.mailapp.data.mail.WebMailLinks
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The formatted view's link hand-off gate (1.3.0): only the
 * schemes the sanitizer lets a link carry may open, and only
 * in the platform's own handler — never inside the mail view.
 */
class WebMailLinksTest {

    @Test
    fun webAndMailLinksHandOff() {
        assertTrue(WebMailLinks.isHandOff("https://example.com/x"))
        assertTrue(WebMailLinks.isHandOff("http://example.com"))
        assertTrue(WebMailLinks.isHandOff("mailto:sentinel@sentinelsafeguard.net"))
        assertTrue(WebMailLinks.isHandOff("  HTTPS://EXAMPLE.COM/x  "))
    }

    @Test
    fun everythingElseGoesNowhere() {
        assertFalse(WebMailLinks.isHandOff("javascript:alert(1)"))
        assertFalse(WebMailLinks.isHandOff("data:text/html,<b>x</b>"))
        assertFalse(WebMailLinks.isHandOff("file:///etc/passwd"))
        assertFalse(WebMailLinks.isHandOff("/relative/path"))
        assertFalse(WebMailLinks.isHandOff(""))
        assertFalse(WebMailLinks.isHandOff("ftp://example.com/x"))
    }
}
