package net.sentinelsafeguard.mailapp.desktop

import androidx.compose.runtime.remember
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.TrayState
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberTrayState
import java.io.File
import net.sentinelsafeguard.mailapp.R
import net.sentinelsafeguard.mailapp.data.CrashCapture
import net.sentinelsafeguard.mailapp.data.CrashDeviceInfo
import net.sentinelsafeguard.mailapp.data.DesktopKv
import net.sentinelsafeguard.mailapp.data.FileCrashReportStorage
import net.sentinelsafeguard.mailapp.DesktopBuildInfo
import net.sentinelsafeguard.mailapp.ui.AppRoot
import net.sentinelsafeguard.mailapp.ui.painterResource
import net.sentinelsafeguard.mailapp.ui.rememberMailViewModel
import net.sentinelsafeguard.mailapp.ui.theme.SentinelTheme

/** The tray the desktop notifications post through (1.1.0):
 *  registered by [main], read by the view-model factory's
 *  new-mail callback. Null until the application scope runs —
 *  a notification attempted before that is simply not posted. */
object DesktopTray {
    @Volatile
    var state: TrayState? = null
}

/** The process-wide crash capture (1.1.0), installed first in
 *  [main] — the desktop twin of Android's AppCrashLog. */
object DesktopCrash {
    var capture: CrashCapture? = null
}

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
//
// 1.1.0: crash capture installs before anything else; a system
// tray presence carries the new-mail notifications the
// while-running IDLE session fires.
fun main(args: Array<String>) {
    val capture = CrashCapture(
        storage = FileCrashReportStorage(
            File(DesktopKv.configDir(), CrashCapture.REPORT_FILE_NAME),
        ),
        info = {
            CrashDeviceInfo(
                deviceLabel = System.getProperty("os.name") ?: "unknown",
                systemLabel = "${System.getProperty("os.name")} " +
                    "${System.getProperty("os.version")} (${System.getProperty("os.arch")})",
                appVersionName = DesktopBuildInfo.VERSION_NAME,
                appVersionCode = DesktopBuildInfo.VERSION_CODE.toLong(),
            )
        },
        log = { it.printStackTrace() },
    )
    DesktopCrash.capture = capture
    capture.installDefaultHandler()

    application {
        val icon = painterResource(R.drawable.mail_mark)
        val trayState = rememberTrayState()
        DesktopTray.state = trayState
        Tray(state = trayState, icon = icon, tooltip = "Sentinel Mail")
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
}
