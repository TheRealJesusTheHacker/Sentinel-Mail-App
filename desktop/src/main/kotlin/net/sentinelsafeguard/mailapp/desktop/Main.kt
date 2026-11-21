package net.sentinelsafeguard.mailapp.desktop

import androidx.compose.runtime.remember
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import net.sentinelsafeguard.mailapp.R
import net.sentinelsafeguard.mailapp.ui.AppRoot
import net.sentinelsafeguard.mailapp.ui.painterResource
import net.sentinelsafeguard.mailapp.ui.rememberMailViewModel
import net.sentinelsafeguard.mailapp.ui.theme.SentinelTheme

// Sentinel Mail desktop entry point (desktop port, 2026-11-13).
// The whole shared UI runs here unchanged: sign-in, folders,
// lists, read, compose, settings, lock — driven by the desktop
// stores behind the same seams the Android app uses.
//
// 1.0.3: a mailto: command-line argument (the app's Windows
// mail-client registration hands clicked mailto links to this
// process) opens a compose session prefilled from the link,
// once the mailbox is unlocked — see MailtoLink + AppRoot's
// external-compose entry.
fun main(args: Array<String>) = application {
    val icon = painterResource(R.drawable.mail_mark)
    Window(
        onCloseRequest = ::exitApplication,
        title = "Sentinel Mail",
        icon = icon,
        state = WindowState(size = DpSize(1180.dp, 800.dp)),
    ) {
        SentinelTheme {
            val viewModel = rememberMailViewModel()
            val mailtoCompose = remember { MailtoLink.firstMailtoArgument(args) }
            AppRoot(
                viewModel = viewModel,
                deepLinkFolder = null,
                deepLinkUid = null,
                deepLinkNonce = 0,
                onDeepLinkConsumed = {},
                externalCompose = mailtoCompose,
                externalComposeNonce = if (mailtoCompose != null) 1 else 0,
                onExternalComposeConsumed = {},
            )
        }
    }
}
