# Sentinel Mail Desktop — ProGuard rules for the Compose release
# build (proguardReleaseJars / createReleaseDistributable).
#
# RESTORED 2026-11-21 for Desktop 1.0.3. This file shipped at
# 1.0.0-1.0.2 (the F2 audit set + the 1.0.2 coroutines rider, commit
# 8dd40ac in the 1.0.2 build line) but was missing from this repo
# tree along with its build.gradle.kts wiring. Without it the
# release pass aborts on the GraalVM dontwarn below, and — worse —
# the ServiceLoader surfaces (Angus providers, the coroutines Swing
# dispatcher) would be shrunk away while their services files
# survive: the exact latent defect that broke Mail Desktop 1.0.1 on
# fresh installs. Every rule names the exact name-based lookup that
# would break without it; no blanket keeps.
#
# The Compose release pass runs with -dontobfuscate (it shrinks, it
# does not rename), so these keeps defend against stripping.

# ---------------------------------------------------------------------
# GraalVM native-image hooks — Angus Mail/Activation ship optional
# nativeimage Feature classes that reference org.graalvm.**; those
# classes are absent on a stock JVM and never loaded. This was the
# file's single original line at 1.0.0.
# ---------------------------------------------------------------------
-dontwarn org.graalvm.nativeimage.hosted.**

# ---------------------------------------------------------------------
# Eclipse Angus Mail — discovered by class name from resource files
# inside its own jars (mirrors the audited Android set in
# app/proguard-rules.pro):
#   META-INF/services/jakarta.mail.Provider        (ServiceLoader)
#   META-INF/javamail.default.providers            (Session)
#   META-INF/mailcap                               (DataHandler)
#   META-INF/services/jakarta.mail.util.StreamProvider
#   META-INF/services/jakarta.activation.spi.*     (angus-activation)
# ---------------------------------------------------------------------
-keep class org.eclipse.angus.mail.imap.IMAPProvider { <init>(); }
-keep class org.eclipse.angus.mail.imap.IMAPSSLProvider { <init>(); }
-keep class org.eclipse.angus.mail.smtp.SMTPProvider { <init>(); }
-keep class org.eclipse.angus.mail.smtp.SMTPSSLProvider { <init>(); }
-keep class org.eclipse.angus.mail.pop3.POP3Provider { <init>(); }
-keep class org.eclipse.angus.mail.pop3.POP3SSLProvider { <init>(); }

-keep class org.eclipse.angus.mail.imap.IMAPStore {
    <init>(jakarta.mail.Session, jakarta.mail.URLName);
}
-keep class org.eclipse.angus.mail.imap.IMAPSSLStore {
    <init>(jakarta.mail.Session, jakarta.mail.URLName);
}
-keep class org.eclipse.angus.mail.smtp.SMTPTransport {
    <init>(jakarta.mail.Session, jakarta.mail.URLName);
}
-keep class org.eclipse.angus.mail.smtp.SMTPSSLTransport {
    <init>(jakarta.mail.Session, jakarta.mail.URLName);
}

-keep class org.eclipse.angus.mail.handlers.text_plain { <init>(); }
-keep class org.eclipse.angus.mail.handlers.text_html { <init>(); }
-keep class org.eclipse.angus.mail.handlers.text_xml { <init>(); }
-keep class org.eclipse.angus.mail.handlers.multipart_mixed { <init>(); }
-keep class org.eclipse.angus.mail.handlers.message_rfc822 { <init>(); }

-keep class org.eclipse.angus.mail.util.MailStreamProvider { <init>(); }
-keep class org.eclipse.angus.activation.MailcapRegistryProviderImpl { <init>(); }
-keep class org.eclipse.angus.activation.MimeTypeRegistryProviderImpl { <init>(); }

# ---------------------------------------------------------------------
# JNA — the credential-store chain (DesktopStores.kt) loads the
# libsecret / crypt32 / kernel32 bindings through JNA's reflective
# Library loader and Structure field mapping; JNA's own internals
# are reached the same way.
# ---------------------------------------------------------------------
-keep class com.sun.jna.** { *; }
-keep class * extends com.sun.jna.Structure { *; }
-keep class * implements com.sun.jna.Library { *; }
-keep class net.sentinelsafeguard.mailapp.data.LibSecret { *; }
-keep class net.sentinelsafeguard.mailapp.data.WinDpapi { *; }
-keep class net.sentinelsafeguard.mailapp.data.WinDpapi$Crypt32 { *; }
-keep class net.sentinelsafeguard.mailapp.data.WinDpapi$Kernel32 { *; }
-keep class net.sentinelsafeguard.mailapp.data.WinDpapi$DataBlob { *; }

# ---------------------------------------------------------------------
# Coroutines service-loader keeps (the 1.0.2 rider) — the
# MainDispatcherFactory implementations, the Swing provider itself,
# and the CoroutineExceptionHandler implementations, all under
# their original names. The 1.0.1 release jar's
# kotlinx-coroutines-swing classes were gutted by shrinking while
# the META-INF/services file survived naming the missing
# SwingDispatcherFactory, and Main.kt touches Dispatchers.Main in a
# top-level initializer, so the failure fired at class-load.
# ---------------------------------------------------------------------
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keep class * implements kotlinx.coroutines.internal.MainDispatcherFactory {
    <init>();
}
-keep class kotlinx.coroutines.swing.SwingDispatcherFactory { *; }
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keep class * implements kotlinx.coroutines.CoroutineExceptionHandler {
    <init>();
}
