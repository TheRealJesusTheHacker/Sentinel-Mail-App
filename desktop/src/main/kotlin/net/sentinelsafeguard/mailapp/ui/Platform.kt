package net.sentinelsafeguard.mailapp.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.sentinelsafeguard.mailapp.R
import net.sentinelsafeguard.mailapp.data.DesktopKv
import net.sentinelsafeguard.mailapp.data.DesktopMailCache
import net.sentinelsafeguard.mailapp.data.DesktopSecureStore
import net.sentinelsafeguard.mailapp.data.DesktopSettingsStore
import net.sentinelsafeguard.mailapp.data.mail.HtmlSanitizer
import net.sentinelsafeguard.mailapp.data.mail.InlineImages
import net.sentinelsafeguard.mailapp.desktop.DesktopStrings
import net.sentinelsafeguard.mailapp.ui.theme.SentinelGreen
import net.sentinelsafeguard.mailapp.ui.theme.SentinelMuted
import net.sentinelsafeguard.mailapp.ui.theme.SentinelShapes
import net.sentinelsafeguard.mailapp.ui.theme.SentinelSurfaceTop
import net.sentinelsafeguard.mailapp.ui.theme.sentinelGlass
import org.jetbrains.skia.Image as SkiaImage

// ---------------------------------------------------------------------------
// Platform.kt — DESKTOP implementations of the port seams.
// Signatures are identical to the Android Platform.kt; behavior
// notes live on each function where desktop genuinely differs.
// ---------------------------------------------------------------------------

private fun stringsFor(locale: Locale): Map<Int, String> =
    if (locale.language == "es") DesktopStrings.ES else DesktopStrings.EN

@Composable
fun stringResource(id: Int): String =
    stringsFor(Locale.getDefault())[id] ?: DesktopStrings.EN[id] ?: ""

@Composable
fun stringResource(id: Int, vararg formatArgs: Any): String {
    val template = stringResource(id)
    return runCatching { String.format(Locale.getDefault(), template, *formatArgs) }
        .getOrDefault(template)
}

/** Format a string-resource template outside composition (the
 *  callback paths). Pure JVM — the Android twin is identical. */
fun formatText(template: String, vararg args: Any): String =
    String.format(Locale.getDefault(), template, *args)

@Composable
fun painterResource(id: Int): Painter {
    val path = when (id) {
        R.drawable.mail_mark -> "images/mail_mark.png"
        else -> "images/sentinel_logo.jpg"
    }
    return remember(path) {
        val bytes = requireNotNull(
            Thread.currentThread().contextClassLoader.getResourceAsStream(path),
        ) { "missing desktop resource $path" }.readAllBytes()
        BitmapPainter(SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap())
    }
}

private object MotionPrefs {
    var enabled: Boolean by mutableStateOf(DesktopKv.pref("reduce_motion") == "1")
        private set

    fun set(value: Boolean) {
        enabled = value
        DesktopKv.setPref("reduce_motion", if (value) "1" else "0")
    }
}

/** Desktop reduced motion is the app's own setting (Settings →
 *  Reduce motion, persisted in the desktop store); there is no
 *  desktop animator-scale equivalent to read. */
@Composable
fun rememberReducedMotion(): Boolean = MotionPrefs.enabled

/** Desktop has no haptic device path; the seams are no-ops. */
@Composable
fun rememberHapticTick(): () -> Unit = remember { {} }

@Composable
fun rememberPrimaryHaptic(): () -> Unit = remember { {} }

/** The build's real version, from the generated
 *  [DesktopBuildInfo] — since 1.1.0 nothing in the source
 *  hardcodes it (through 1.0.3 this seam returned a literal
 *  "1.0.3" and code 1, free to drift from the shipped package). */
@Composable
fun appVersionName(): String = net.sentinelsafeguard.mailapp.DesktopBuildInfo.VERSION_NAME

@Composable
fun appVersionCode(): Int = net.sentinelsafeguard.mailapp.DesktopBuildInfo.VERSION_CODE

@Composable
fun rememberMailViewModel(): MailViewModel {
    val vm = remember {
        MailViewModel(
            secureStore = DesktopSecureStore(),
            settingsStore = DesktopSettingsStore(),
            cache = DesktopMailCache(),
            onSignOutPlatform = {},
            crashCapture = net.sentinelsafeguard.mailapp.desktop.DesktopCrash.capture,
            onNewMailArrived = { summaries ->
                // Tray notifications (1.1.0): the same notice
                // shapes the phone posts (NewMailNotice decides),
                // rendered by the tray Main.kt registered.
                val tray = net.sentinelsafeguard.mailapp.desktop.DesktopTray.state
                if (tray != null) {
                    val strings = stringsFor(java.util.Locale.getDefault())
                    val notices = net.sentinelsafeguard.mailapp.data.mail.NewMailNotice.notices(
                        summaries,
                        net.sentinelsafeguard.mailapp.data.mail.NewMailNotice.Templates(
                            summaryTitle = { count ->
                                runCatching {
                                    String.format(
                                        strings[R.string.notif_new_many] ?: "%d new messages",
                                        count,
                                    )
                                }.getOrDefault("$count new messages")
                            },
                            summaryBody = { from ->
                                runCatching {
                                    String.format(strings[R.string.notif_from] ?: "From %s", from)
                                }.getOrDefault(from)
                            },
                        ),
                    )
                    for (notice in notices) {
                        runCatching {
                            tray.sendNotification(
                                androidx.compose.ui.window.Notification(
                                    notice.title,
                                    notice.body,
                                    androidx.compose.ui.window.Notification.Type.Info,
                                ),
                            )
                        }
                    }
                }
            },
            // The versions feed carries Android editions only —
            // the desktop check honestly reports no signal and
            // offers the products page (see UpdateCheck).
            updateVersionCode = null,
        ).also { it.startRunningChecker() }
    }
    DisposableEffect(vm) {
        onDispose { vm.close() }
    }
    return vm
}

/** Open an http/https/mailto URL in the OS default handler —
 *  never inside the app. Used by the update hand-off and the
 *  formatted view's links. */
@Composable
fun rememberOpenExternalUrl(): (String) -> Unit {
    val uriHandler = LocalUriHandler.current
    return remember(uriHandler) {
        { url: String ->
            if (net.sentinelsafeguard.mailapp.data.mail.WebMailLinks.isHandOff(url)) {
                runCatching { uriHandler.openUri(url) }
            }
            Unit
        }
    }
}

/**
 * The Settings diagnostics surface (1.1.0): the stored crash
 * report, read-only, with Save (a native save dialog — the
 * report leaves the machine only through the user's own hand;
 * saving clears it, per the stated Hermes rule) and Clear.
 * When nothing is stored, the section says so plainly.
 */
@Composable
fun PlatformDiagnosticsSection(viewModel: MailViewModel) {
    var report by remember { mutableStateOf(viewModel.crashReport()) }
    Text(
        stringResource(R.string.settings_diagnostics),
        style = MaterialTheme.typography.titleMedium,
    )
    Spacer(Modifier.height(6.dp))
    val current = report
    if (current == null) {
        Text(
            stringResource(R.string.settings_diagnostics_none),
            color = SentinelMuted,
            style = MaterialTheme.typography.bodyMedium,
        )
    } else {
        Text(
            stringResource(R.string.settings_diagnostics_explainer),
            color = SentinelMuted,
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            current,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                .padding(10.dp),
        )
        Row(Modifier.padding(top = 8.dp)) {
            androidx.compose.material3.OutlinedButton(onClick = {
                val dialog = FileDialog(null as Frame?, "Save crash report", FileDialog.SAVE)
                dialog.file = "sentinel-mail-crash-report.txt"
                dialog.isVisible = true
                val dir = dialog.directory
                val name = dialog.file
                if (dir != null && name != null) {
                    runCatching { File(dir, name).writeText(current) }
                    // Stated rule: once the hand-off has fired,
                    // the report has been handed over — clear it.
                    viewModel.crashReportShared()
                    report = null
                }
            }) { Text(stringResource(R.string.settings_diagnostics_save)) }
            androidx.compose.material3.TextButton(onClick = {
                viewModel.clearCrashReport()
                report = null
            }) { Text(stringResource(R.string.settings_diagnostics_clear)) }
        }
    }
}

/** Window-focus twin of Android's MainActivity relock law: after
 *  about five minutes without focus, returning re-locks (when the
 *  lock is armed). */
@Composable
fun PlatformLifecycleEffects(viewModel: MailViewModel) {
    val focused = LocalWindowInfo.current.isWindowFocused
    var unfocusedAt by remember { mutableStateOf(0L) }
    LaunchedEffect(focused) {
        if (!focused) {
            unfocusedAt = System.currentTimeMillis()
        } else {
            if (unfocusedAt > 0 &&
                System.currentTimeMillis() - unfocusedAt > 5 * 60 * 1000L
            ) {
                viewModel.lockNow()
            }
            unfocusedAt = 0L
        }
    }
}

/** The desktop checker reads the interval live on every tick
 *  (MailViewModel.startRunningChecker), so there is no worker to
 *  reschedule when the setting changes. */
@Composable
fun rememberCheckScheduler(): () -> Unit = remember { {} }

/** Desktop-only settings section: the Reduce motion switch and
 *  the honest credential-storage label for THIS machine — OS key
 *  storage when it is actually in use, the labeled file fallback
 *  when it is not — plus the desktop checks note. */
@Composable
fun PlatformExtraSettings() {
    val reduceMotionLabel = stringResource(R.string.settings_reduce_motion)
    Spacer(Modifier.height(18.dp))
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                stringResource(R.string.settings_reduce_motion),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                stringResource(R.string.settings_reduce_motion_body),
                style = MaterialTheme.typography.bodySmall,
                color = SentinelMuted,
            )
        }
        Switch(
            checked = MotionPrefs.enabled,
            modifier = Modifier.semantics {
                contentDescription = reduceMotionLabel
            },
            onCheckedChange = { MotionPrefs.set(it) },
        )
    }
    Spacer(Modifier.height(8.dp))
    Text(
        stringResource(R.string.desktop_checks_note),
        style = MaterialTheme.typography.bodySmall,
        color = SentinelMuted,
    )
    Spacer(Modifier.height(4.dp))
    Text(
        stringResource(
            if (DesktopKv.osKeyStorageActive) {
                R.string.about_storage_os
            } else {
                R.string.about_storage_fallback
            },
        ),
        style = MaterialTheme.typography.bodySmall,
        color = SentinelMuted,
    )
}

fun lockBodyRes(): Int = R.string.lock_body_desktop

fun lockExplainerRes(): Int = R.string.settings_lock_explainer_desktop

/** Desktop posts no system notifications, so there is no
 *  permission to explain or request — the explainer never opens.
 *  New mail surfaces in-app (see the notifications section). */
@Composable
fun PlatformNotificationExplainer(viewModel: MailViewModel) {
}

/** The desktop notifications section (1.1.0): REAL switches
 *  now — the master switch gates the tray notifications the
 *  while-running IDLE session fires (through 1.0.3 this section
 *  was an honest note that desktop posted none; the note is
 *  retired because the implementation exists), and the push
 *  switch gates the IDLE session itself, with the interval
 *  poll as the standing fallback. Copy stays precise about the
 *  boundary: notifications arrive while the app is open. */
@Composable
fun PlatformNotificationsSection(viewModel: MailViewModel) {
    val settings = viewModel.settingsStore
    var notificationsOn by remember { mutableStateOf(settings.notificationsEnabled) }
    var pushOn by remember { mutableStateOf(settings.pushEnabled) }
    val notificationsLabel = stringResource(R.string.settings_notifications)
    val pushLabel = stringResource(R.string.settings_push)
    Text(
        stringResource(R.string.settings_notifications),
        style = MaterialTheme.typography.titleMedium,
    )
    Spacer(Modifier.height(6.dp))
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(
                    if (notificationsOn) R.string.settings_notifications_on
                    else R.string.settings_notifications_off,
                ),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                stringResource(R.string.desktop_notifications_body),
                color = SentinelMuted,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Switch(
            checked = notificationsOn,
            modifier = Modifier.semantics {
                contentDescription = notificationsLabel
            },
            onCheckedChange = { on ->
                notificationsOn = on
                settings.notificationsEnabled = on
            },
        )
    }
    if (notificationsOn) {
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.settings_push),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    stringResource(R.string.desktop_push_explainer),
                    color = SentinelMuted,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Switch(
                checked = pushOn,
                modifier = Modifier.semantics {
                    contentDescription = pushLabel
                },
                onCheckedChange = { on ->
                    pushOn = on
                    settings.pushEnabled = on
                },
            )
        }
    }
}

/** Desktop unlock is PIN only — no biometric row is rendered. */
@Composable
fun PlatformBiometricButton(
    viewModel: MailViewModel,
    hasPin: Boolean,
    setError: (String?) -> Unit,
) {
}

/** Desktop twin of the Android enrolment seam (1.3.1): the
 *  desktop lock is PIN only — Compose Desktop has no Windows
 *  Hello / Touch ID seam, and nothing here pretends otherwise.
 *  The callback fires at once so the PIN unlock proceeds. */
@Composable
fun PlatformBiometricEnroll(
    requested: Boolean,
    onDone: () -> Unit,
) {
    LaunchedEffect(requested) {
        if (requested) onDone()
    }
}

// ---------------------------------------------------------------------------
// Formatted mail — the native Compose rendering.
//
// Android shows the sanitized HTML in a locked-down WebView;
// Compose Desktop has no WebView, so the desktop twin renders the
// same sanitized block model natively (HtmlBlocks). The security
// shape is unchanged: only HtmlSanitizer output reaches the
// renderer, the message's own CID images are inlined first as
// data: URIs, and remote images are fetched ONLY when the reader
// loaded images for this message — until then an http(s) image
// renders as a labeled placeholder and nothing is fetched.
// ---------------------------------------------------------------------------

@Composable
fun FormattedMailView(
    html: String,
    inlineParts: Map<String, InlineImages.Part>,
    loadImages: Boolean,
) {
    val blocks = remember(html, inlineParts) {
        HtmlBlocks.parse(HtmlSanitizer.sanitize(InlineImages.inlineIntoHtml(html, inlineParts)))
    }
    // The glass frame (1.1.0 elevation): the formatted message
    // sits in a Sentinel glass card, distinct from the header
    // above it — the desktop twin of the phone's framed WebView.
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .sentinelGlass(SentinelShapes.medium)
            .padding(horizontal = 18.dp, vertical = 12.dp),
    ) {
        blocks.forEach { block ->
            when (block) {
                is HtmlBlock.Heading -> {
                    Text(
                        block.text,
                        style = when (block.level) {
                            1 -> MaterialTheme.typography.titleLarge
                            2 -> MaterialTheme.typography.titleMedium
                            else -> MaterialTheme.typography.titleSmall
                        },
                        modifier = Modifier.padding(vertical = 6.dp),
                    )
                }
                is HtmlBlock.Paragraph -> {
                    LinkedText(block.text, MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(8.dp))
                }
                is HtmlBlock.Quote -> {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(androidx.compose.foundation.layout.IntrinsicSize.Min)
                            .padding(vertical = 4.dp),
                    ) {
                        Box(
                            Modifier
                                .padding(end = 10.dp)
                                .background(SentinelGreen)
                                .fillMaxHeight()
                                .width(3.dp),
                        )
                        LinkedText(
                            block.text,
                            MaterialTheme.typography.bodyLarge,
                            color = SentinelMuted,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                }
                is HtmlBlock.Pre -> {
                    Text(
                        block.text,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = FontFamily.Monospace,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(SentinelSurfaceTop)
                            .padding(10.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                }
                is HtmlBlock.ListBlock -> {
                    block.items.forEachIndexed { idx, item ->
                        Row(Modifier.fillMaxWidth().padding(start = 8.dp, bottom = 3.dp)) {
                            Text(
                                if (block.ordered) "${idx + 1}. " else "• ",
                                style = MaterialTheme.typography.bodyLarge,
                                color = SentinelMuted,
                            )
                            LinkedText(item, MaterialTheme.typography.bodyLarge)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
                is HtmlBlock.ImageBlock -> {
                    MailImage(block, loadImages)
                    Spacer(Modifier.height(8.dp))
                }
                is HtmlBlock.TableBlock -> {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .background(SentinelSurfaceTop)
                            .padding(8.dp),
                    ) {
                        block.rows.forEachIndexed { r, row ->
                            if (r > 0) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                                )
                            }
                            Row(Modifier.fillMaxWidth()) {
                                row.forEach { cell ->
                                    Box(Modifier.weight(1f).padding(4.dp)) {
                                        LinkedText(
                                            cell,
                                            MaterialTheme.typography.bodyMedium,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                HtmlBlock.Rule -> {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
            }
        }
    }
}

/**
 * A paragraph with live links (the only annotation the block
 * model emits is "URL", and the model styles those spans
 * emerald + underlined, so a link READS as a link).
 *
 * 1.1.0 (owner addendum — "it's not live … and it's super hard
 * to copy"): a primary click opens the link in the OS handler;
 * a RIGHT click on a link raises a menu with Open and
 * "Copy link address" — the copy takes the annotation's HREF,
 * so it works when the visible text says something else
 * entirely. Paragraphs without links are plain selectable text:
 * select-and-copy works on the words themselves. Through 1.0.3
 * this used ClickableText — clicks opened, but nothing anywhere
 * could be copied and the text could not even be selected.
 */
@Composable
private fun LinkedText(
    text: androidx.compose.ui.text.AnnotatedString,
    style: androidx.compose.ui.text.TextStyle,
    color: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified,
) {
    val uriHandler = LocalUriHandler.current
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    if (text.getStringAnnotations("URL", 0, text.length).isEmpty()) {
        androidx.compose.foundation.text.selection.SelectionContainer {
            Text(text, style = style, color = color)
        }
        return
    }
    var layout by remember { mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
    var menuUrl by remember { mutableStateOf<String?>(null) }
    var menuOffset by remember { mutableStateOf(androidx.compose.ui.unit.DpOffset.Zero) }
    Box {
        Text(
            text,
            style = style,
            color = color,
            onTextLayout = { layout = it },
            modifier = Modifier.pointerInput(text) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.type !=
                            androidx.compose.ui.input.pointer.PointerEventType.Press
                        ) {
                            continue
                        }
                        val press = event.changes.firstOrNull() ?: continue
                        val result = layout ?: continue
                        if (press.position.x < 0 || press.position.y < 0) continue
                        val offset = runCatching {
                            result.getOffsetForPosition(press.position)
                        }.getOrNull() ?: continue
                        val url = text.getStringAnnotations("URL", offset, offset)
                            .firstOrNull()?.item ?: continue
                        when {
                            event.buttons.isSecondaryPressed -> {
                                menuOffset = androidx.compose.ui.unit.DpOffset(
                                    press.position.x.toDp(),
                                    press.position.y.toDp(),
                                )
                                menuUrl = url
                                press.consume()
                            }
                            event.buttons.isPrimaryPressed -> {
                                if (net.sentinelsafeguard.mailapp.data.mail.WebMailLinks
                                        .isHandOff(url)
                                ) {
                                    runCatching { uriHandler.openUri(url) }
                                }
                                press.consume()
                            }
                        }
                    }
                }
            },
        )
        val url = menuUrl
        if (url != null) {
            androidx.compose.material3.DropdownMenu(
                expanded = true,
                onDismissRequest = { menuUrl = null },
                offset = menuOffset,
            ) {
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(stringResource(R.string.read_link_open)) },
                    onClick = {
                        menuUrl = null
                        if (net.sentinelsafeguard.mailapp.data.mail.WebMailLinks
                                .isHandOff(url)
                        ) {
                            runCatching { uriHandler.openUri(url) }
                        }
                    },
                )
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(stringResource(R.string.read_link_copy)) },
                    onClick = {
                        clipboard.setText(androidx.compose.ui.text.AnnotatedString(url))
                        menuUrl = null
                    },
                )
            }
        }
    }
}

@Composable
private fun MailImage(block: HtmlBlock.ImageBlock, loadImages: Boolean) {
    val src = block.src
    when {
        src.startsWith("data:image/", ignoreCase = true) -> {
            val bitmap = remember(src) { decodeDataImage(src) }
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = block.alt,
                    contentScale = ContentScale.FillWidth,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp),
                )
            } else {
                ImagePlaceholder(block.alt)
            }
        }
        src.startsWith("http://", ignoreCase = true) ||
            src.startsWith("https://", ignoreCase = true) -> {
            if (!loadImages) {
                // Blocked by default — the privacy rule. Nothing
                // is fetched; the placeholder is all that renders.
                ImagePlaceholder(block.alt)
            } else {
                val bitmap by produceState<ImageBitmap?>(null, src) {
                    value = withContext(Dispatchers.IO) { fetchImage(src) }
                }
                val bmp = bitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = block.alt,
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp),
                    )
                } else {
                    ImagePlaceholder(block.alt)
                }
            }
        }
        else -> ImagePlaceholder(block.alt)
    }
}

@Composable
private fun ImagePlaceholder(alt: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(SentinelSurfaceTop)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            alt.ifBlank { "Image" },
            color = SentinelMuted,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

private fun decodeDataImage(src: String): ImageBitmap? = runCatching {
    val comma = src.indexOf(',')
    if (comma < 0) return null
    val bytes = Base64.getDecoder().decode(src.substring(comma + 1))
    SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap()
}.getOrNull()

private fun fetchImage(src: String): ImageBitmap? = runCatching {
    val conn = (URL(src).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000
        readTimeout = 15_000
        instanceFollowRedirects = true
        setRequestProperty(
            "User-Agent",
            "SentinelMailDesktop/${net.sentinelsafeguard.mailapp.DesktopBuildInfo.VERSION_NAME}",
        )
    }
    val bytes = conn.inputStream.use { it.readBytes() }
    if (bytes.size > 10 * 1024 * 1024) {
        null
    } else {
        SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap()
    }
}.getOrNull()

/** Decode image bytes for the in-place attachment preview. */
fun decodeImageBitmap(bytes: ByteArray): ImageBitmap? = runCatching {
    SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap()
}.getOrNull()

/**
 * The attachment save flow's platform half: the native save
 * dialog. The callback receives a writer for the chosen file, or
 * null when the reader cancelled.
 */
@Composable
fun rememberAttachmentSaveLauncher(
    onResult: (writer: ((ByteArray) -> Unit)?) -> Unit,
): (String) -> Unit {
    val callback by androidx.compose.runtime.rememberUpdatedState(onResult)
    return remember {
        { suggestedName: String ->
            val dialog = FileDialog(null as Frame?, "Save attachment", FileDialog.SAVE)
            dialog.file = suggestedName
            dialog.isVisible = true
            val dir = dialog.directory
            val name = dialog.file
            if (dir == null || name == null) {
                callback(null)
            } else {
                val target = File(dir, name)
                callback { bytes -> target.writeBytes(bytes) }
            }
        }
    }
}

/**
 * Open a downloaded attachment with the OS default application:
 * the bytes land in the app's per-user "opened" folder first
 * (the desktop twin of Android's cache + FileProvider hand-off).
 */
@Composable
fun rememberExternalFileOpener(): (fileName: String, mimeType: String, bytes: ByteArray) -> Unit =
    remember {
        { fileName: String, _: String, bytes: ByteArray ->
            runCatching {
                val dir = File(DesktopKv.configDir(), "opened").apply { mkdirs() }
                val safeName = fileName
                    .replace(Regex("[^A-Za-z0-9._-]"), "_")
                    .ifBlank { "attachment" }
                val file = File(dir, safeName)
                file.writeBytes(bytes)
                if (java.awt.Desktop.isDesktopSupported()) {
                    java.awt.Desktop.getDesktop().open(file)
                } else {
                    ProcessBuilder("xdg-open", file.absolutePath).start()
                }
            }
            Unit
        }
    }

/**
 * The compose file picker: the native open dialog (multiple
 * selection); files are read from the filesystem and handed to
 * the shared screen, which applies the size cap.
 */
@Composable
fun rememberFilePicker(
    onFiles: (List<PickedAttachment>) -> Unit,
    onReadError: (String) -> Unit,
): () -> Unit {
    val filesCallback by androidx.compose.runtime.rememberUpdatedState(onFiles)
    val errorCallback by androidx.compose.runtime.rememberUpdatedState(onReadError)
    return remember {
        {
            val dialog = FileDialog(null as Frame?, "Attach files", FileDialog.LOAD)
            dialog.isMultipleMode = true
            dialog.isVisible = true
            val picked = mutableListOf<PickedAttachment>()
            for (file in dialog.files.orEmpty()) {
                try {
                    val bytes = file.readBytes()
                    val mime = runCatching {
                        java.nio.file.Files.probeContentType(file.toPath())
                    }.getOrNull() ?: java.net.URLConnection.guessContentTypeFromName(file.name)
                        ?: "application/octet-stream"
                    picked += PickedAttachment(file.name, mime, bytes)
                } catch (e: Exception) {
                    errorCallback(e.message ?: "")
                }
            }
            if (picked.isNotEmpty()) filesCallback(picked)
            Unit
        }
    }
}

/** Desktop has no camera attach: the compose screen's camera row
 *  is absent on desktop (not rendered), per the port's honest
 *  dispositions. */
@Composable
fun platformHasCamera(): Boolean = false

@Composable
fun rememberCameraAttach(onPhoto: (ByteArray) -> Unit): () -> Unit = remember { {} }
