package net.sentinelsafeguard.mailapp.desktop

import net.sentinelsafeguard.mailapp.data.mail.ComposeModel
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * RFC 6068 `mailto:` parsing for the desktop's Windows mailto:
 * registration (desktop 1.0.3). When Windows hands the installed
 * app a mailto link, the shell passes it as the first
 * command-line argument; [parse] turns it into the compose
 * session the shared UI opens — recipient in the address part,
 * `subject` / `body` / `cc` / `bcc` from the query fields,
 * percent-decoded as the RFC specifies (a literal `+` stays a
 * plus: mailto fields are percent-encoded, not form-encoded).
 * Anything that is not a mailto link parses to null and the app
 * simply opens on the mailbox, as before.
 */
object MailtoLink {

    fun parse(argument: String?): ComposeModel? {
        val raw = argument?.trim().orEmpty()
        if (!raw.startsWith("mailto:", ignoreCase = true)) return null
        val rest = raw.substring("mailto:".length)
        val queryStart = rest.indexOf('?')
        val addressPart = if (queryStart >= 0) rest.substring(0, queryStart) else rest
        val query = if (queryStart >= 0) rest.substring(queryStart + 1) else ""

        val fields = mutableMapOf<String, String>()
        for (pair in query.split('&')) {
            if (pair.isEmpty()) continue
            val eq = pair.indexOf('=')
            val name = (if (eq >= 0) pair.substring(0, eq) else pair).lowercase()
            val value = if (eq >= 0) pair.substring(eq + 1) else ""
            fields[name] = decode(value)
        }

        val to = listOf(decode(addressPart), fields["to"].orEmpty())
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(", ")
        return ComposeModel(
            to = to,
            cc = fields["cc"].orEmpty().trim(),
            bcc = fields["bcc"].orEmpty().trim(),
            subject = fields["subject"].orEmpty(),
            body = fields["body"].orEmpty(),
        )
    }

    /** The first mailto: argument in a process argument list. */
    fun firstMailtoArgument(args: Array<String>): ComposeModel? =
        args.firstOrNull { it.startsWith("mailto:", ignoreCase = true) }
            ?.let { parse(it) }

    private fun decode(value: String): String =
        runCatching {
            URLDecoder.decode(
                value.replace("+", "%2B"),
                StandardCharsets.UTF_8.name(),
            )
        }.getOrDefault(value)
}
