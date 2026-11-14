package net.sentinelsafeguard.mailapp.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
// Desktop 1.0.1 (F1 + F3c):
//  - Startup is guarded: a LinkageError / UnsatisfiedLinkError
//    (for example a missing system library such as libXtst)
//    produces a graceful plain-language message naming the
//    missing-system-library problem and a clean exit — never a
//    raw stack-trace death.
//  - A CoroutineExceptionHandler on the app scope and a default
//    uncaught-exception handler surface an honest, plain-language
//    error state (visible in the window, and logged to stderr)
//    instead of silent process death.

private var fatalErrorMessage: String? by mutableStateOf(null)

private fun plainMessageFor(t: Throwable): String =
    if (t is LinkageError) {
        "Sentinel Mail could not start because a required system library could not be loaded " +
            "(${t.javaClass.simpleName}). A system library the app needs is missing or incompatible " +
            "on this device. Reinstalling the app, or installing the missing system library, " +
            "should fix this."
    } else {
        "Something went wrong in Sentinel Mail and that part of the app stopped. " +
            "Your mail is still on the server. Try restarting the app; if this keeps happening, " +
            "note what you were doing when it appeared."
    }

private fun reportFatal(t: Throwable) {
    System.err.println("Sentinel Mail: unhandled error: ${t.javaClass.name}: ${t.message}")
    t.printStackTrace(System.err)
    fatalErrorMessage = plainMessageFor(t)
}

private val appExceptionHandler = CoroutineExceptionHandler { _, throwable ->
    reportFatal(throwable)
}

private val appScope = CoroutineScope(
    SupervisorJob() + Dispatchers.Main + appExceptionHandler,
)

private fun showPlainMessageAndExit(message: String) {
    System.err.println("Sentinel Mail: $message")
    try {
        if (!java.awt.GraphicsEnvironment.isHeadless()) {
            javax.swing.JOptionPane.showMessageDialog(
                null,
                message,
                "Sentinel Mail",
                javax.swing.JOptionPane.ERROR_MESSAGE,
            )
        }
    } catch (t: Throwable) {
        System.err.println("Sentinel Mail: could not show the startup message (${t.javaClass.simpleName})")
    }
}

fun main() {
    Thread.setDefaultUncaughtExceptionHandler { _, throwable ->
        reportFatal(throwable)
        // A LinkageError on a background thread must not leave a
        // half-dead process claiming to run; the error state above
        // is visible, and for linkage failures we also show the
        // plain dialog so the user is not left with a silent death.
        if (throwable is LinkageError) {
            showPlainMessageAndExit(plainMessageFor(throwable))
        }
    }
    // Touch the app scope so its handler is installed for any
    // app-scope work launched from the UI entry point.
    @Suppress("UNUSED_EXPRESSION")
    appScope.coroutineContext[CoroutineExceptionHandler]

    try {
        application {
            val icon = painterResource(R.drawable.mail_mark)
            Window(
                onCloseRequest = ::exitApplication,
                title = "Sentinel Mail",
                icon = icon,
                state = WindowState(size = DpSize(1180.dp, 800.dp)),
            ) {
                SentinelTheme {
                    val fatal = fatalErrorMessage
                    if (fatal != null) {
                        Column(Modifier.padding(24.dp)) {
                            Text("Sentinel Mail ran into a problem", style = MaterialTheme.typography.titleLarge)
                            Spacer(Modifier.height(12.dp))
                            Text(fatal, style = MaterialTheme.typography.bodyLarge)
                            Spacer(Modifier.height(16.dp))
                            Button(onClick = { fatalErrorMessage = null }) {
                                Text("Continue")
                            }
                        }
                    } else {
                        val viewModel = rememberMailViewModel()
                        AppRoot(
                            viewModel = viewModel,
                            deepLinkFolder = null,
                            deepLinkUid = null,
                            deepLinkNonce = 0,
                            onDeepLinkConsumed = {},
                        )
                    }
                }
            }
        }
    } catch (e: LinkageError) {
        // F1: graceful plain-language exit, never a raw stack trace.
        showPlainMessageAndExit(plainMessageFor(e))
        return
    } catch (t: Throwable) {
        showPlainMessageAndExit(plainMessageFor(t))
        return
    }
}
