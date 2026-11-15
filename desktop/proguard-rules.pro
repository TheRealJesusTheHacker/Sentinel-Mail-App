# ProGuard rules for the desktop RELEASE build (added 2026-11-14 for
# the Windows CI build; Angus/JNA keeps audited and mirrored
# 2026-11-14 for Desktop 1.0.1).
# The Compose plugin's default release configuration aborts on
# unresolved references; the classes below are OPTIONAL integrations
# referenced by libraries in the graph (platform hooks that are
# absent on a desktop JVM by design — the same graph shipped in the
# Linux .deb). -dontwarn only silences the check for those absent
# optional classes.
-dontwarn org.graalvm.nativeimage.hosted.**

# ---------------------------------------------------------------------
# Eclipse Angus Mail — KEEP SET mirrored from the audited Android
# rules (app/proguard-rules.pro lines 36-84, Desktop 1.0.1 F2).
#
# Angus discovers almost everything by class name, from resource
# files inside its own jars:
#   META-INF/services/jakarta.mail.Provider        (ServiceLoader)
#     -> the six Provider classes below
#   META-INF/javamail.default.providers            (Session)
#     -> the Store/Transport classes below, built via their
#        (Session, URLName) constructors
#   META-INF/mailcap                               (DataHandler)
#     -> the content-handler classes below
#   META-INF/services/jakarta.mail.util.StreamProvider
#   META-INF/services/jakarta.activation.spi.*
# The app uses Session.getStore/getTransport (shared
# data/mail/MailService.kt), so without these keeps every sign-in
# on the obfuscated release build fails with NoSuchProviderException.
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
# JNA — binds by name at runtime (Desktop 1.0.1 F2/F3).
# JNA's own classes, every Structure subclass (fields are read by
# reflection in field order), and the app's own JNA interfaces in
# desktop DesktopStores.kt, kept by name with their members:
# LibSecret (libsecret), WinDpapi.Crypt32 / WinDpapi.Kernel32
# (DPAPI), and the WinDpapi.DataBlob structure class.
# ---------------------------------------------------------------------
-keep class com.sun.jna.** { *; }
-keep class * extends com.sun.jna.Structure { *; }
-keep class * implements com.sun.jna.Library { *; }
-keep interface net.sentinelsafeguard.mailapp.data.LibSecret { *; }
-keep class net.sentinelsafeguard.mailapp.data.WinDpapi { *; }
-keep interface net.sentinelsafeguard.mailapp.data.WinDpapi$Crypt32 { *; }
-keep interface net.sentinelsafeguard.mailapp.data.WinDpapi$Kernel32 { *; }
-keep class net.sentinelsafeguard.mailapp.data.WinDpapi$DataBlob { *; }

# ---------------------------------------------------------------------
# kotlinx-coroutines — Main dispatcher ServiceLoader contract
# (Desktop 1.0.2 fix; WITHOUT-ME R-1 conviction, 2026-11-15).
#
# Dispatchers.Main on the desktop resolves through ServiceLoader:
# kotlinx-coroutines-swing's jar carries
#   META-INF/services/kotlinx.coroutines.internal.MainDispatcherFactory
#     -> kotlinx.coroutines.swing.SwingDispatcherFactory
# and MainDispatcherLoader instantiates the named provider by class
# name at first touch (Main.kt's appScope initializer touches
# Dispatchers.Main at class-load). The 1.0.1 rules had NO coroutines
# keeps, so ProGuard stripped/renamed the provider class while the
# services file still named it: every launch of the shipped Windows
# build died with
#   ServiceConfigurationError: ...MainDispatcherFactory:
#   Provider kotlinx.coroutines.swing.SwingDispatcherFactory not found
# (proof runs 43695976489 / 43696305834 / 43696889575).
#
# The keeps below are the targeted set kotlinx-coroutines itself
# ships as consumer rules — the factory interface name, every
# MainDispatcherFactory implementation, and the Swing provider
# itself, all under their original names. No broad keeps.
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
