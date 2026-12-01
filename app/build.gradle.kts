plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// ---------------------------------------------------------------------------
// Release signing — the owner's custodied key only, never the debug key
// (the family Sphinx pattern; secret names match the release-environment
// secrets sealed into this repo, identical to the Command App repo's).
//
// Signing material comes ONLY from the environment; nothing secret is
// stored in this repo:
//   SENTINEL_APP_KEYSTORE           path to the owner's PKCS12 keystore file
//   SENTINEL_APP_KEYSTORE_PASSWORD  keystore password
//   SENTINEL_APP_KEY_ALIAS          key alias inside the keystore
//   SENTINEL_APP_KEY_PASSWORD       key password
//
// All four set  -> release builds sign with the owner's key.
// Some set      -> configuration fails: a half-set signing setup is a
//                  mistake, not a mode. No fallback key exists.
// None set      -> release builds stay UNSIGNED (compile proof only);
//                  the signed* task below refuses to run.
// ---------------------------------------------------------------------------
val signingEnvNames = listOf(
    "SENTINEL_APP_KEYSTORE",
    "SENTINEL_APP_KEYSTORE_PASSWORD",
    "SENTINEL_APP_KEY_ALIAS",
    "SENTINEL_APP_KEY_PASSWORD",
)
val signingEnv = signingEnvNames.associateWith { System.getenv(it) }
val presentSigningEnv = signingEnv.filterValues { !it.isNullOrBlank() }
val releaseSigningReady = presentSigningEnv.size == signingEnvNames.size

if (presentSigningEnv.isNotEmpty() && !releaseSigningReady) {
    throw GradleException(
        "Sentinel Mail App release signing is only partly configured. Set all four of " +
            signingEnvNames.joinToString(", ") + " — or none of them. " +
            "A signed build needs the owner's custodied keystore; there is no fallback key."
    )
}

android {
    namespace = "net.sentinelsafeguard.mailapp"
    compileSdk = 35

    defaultConfig {
        applicationId = "net.sentinelsafeguard.mailapp"
        minSdk = 26
        targetSdk = 35
        // 1.0.0 (2026-11-09, owner order): the second app in the
        // Sentinel phone-app family — a dedicated native mail app
        // for Sentinel Mail (the owner's self-hosted Postfix/Dovecot
        // server). Direct IMAP/SMTP with the family's audited mail
        // engine (ported from the Command App's mail module, same
        // TLS posture: platform chain validation + SPKI anchor
        // pinning), Keystore-backed credential storage, app lock,
        // periodic new-mail checks (honestly named — never "push").
        // 1.1.0 (2026-11-10): the premium polish pass — folder
        // canonical dedupe (the ×3 fix) + true-purpose labels,
        // the full estate color scheme (no Material baseline
        // purple anywhere; emerald compose FABs), the estate
        // motion layer (screen transitions, M-09 entrances, the
        // M-08 send morph with the M-06 drawn tick, haptics,
        // reduced-motion honored throughout), and the premium
        // audit fixes itemized in the program record.
        // 1.2.0 (2026-11-10): THE PERFECT SWEEP — notification
        // completion (permission explainer + request, summary
        // notifications, in-app-seen suppression, the Settings
        // master switch), reading completion (per-sender image
        // memory, CID inline images rendered in place, attachment
        // preview + save-to-file), the encrypted offline cache
        // (folders/lists/opened messages on disk, browsable
        // offline, honestly labeled), compose completion
        // (per-identity signatures, undo-send window, correspondent
        // autocomplete, camera attach, the reply-to-self fix),
        // organization (folder create/rename/delete behind rails,
        // conversation threading, snooze with disclosed-approximate
        // returns), all-folders search with stated scope + recent
        // searches, full EN/ES string externalization, quota when
        // the server answers, and the About block. Itemized in the
        // program record's 1.2.0 section.
        // 1.2.1 (2026-11-10): the Mail App's own icon — concept A,
        // commissioned and approved by the owner ("different from
        // the actual logo — similar not same"): the Sentinel
        // triangle with the envelope flap folded into it, emerald
        // on #060806. Launcher package + notification silhouette
        // only, mechanically derived from the approved master at
        // brand/sentinel-mail-icon-master.png; every in-app
        // company surface keeps the real Sentinel Safeguard logo.
        // 1.2.3 (2026-11-20): the performance fix pass (audit
        // ~/workspace/mail-app-perf-audit-2026-11-20) — ONE
        // persistent IMAP connection per session instead of a
        // connect/login/close per action; the message list renders
        // from the batched header fetch alone (no per-message
        // body peeks) and refreshes incrementally by UID; the
        // disk cache renders first on open; bounded retry with
        // backoff so one dropped connection no longer fails a
        // load; unread counts via STATUS instead of opening every
        // folder; and the offline state can no longer latch — it
        // retries on a timer and clears the moment a connection
        // succeeds. No behavior or UI changes beyond speed.
        // 1.2.4 (2026-11-20): the estate's automatic biometric
        // standard (owner order, Command App pattern) reaches
        // the app lock — when the lock screen appears and the
        // device can authenticate, the system prompt shows on
        // its own; the "Unlock with biometrics" button is
        // gone. Dismissing the prompt leaves the app PIN as
        // the way in, and the anti-brick fallbacks for a
        // PIN-less lock are unchanged. The decisions live in
        // the pure BiometricUnlockLogic; nothing else changes.
        // 1.3.0 (2026-11-30): THE PREMIUM RELEASE (program
        // record ~/workspace/mail-premium-2026-11-30) — IMAP
        // IDLE push (a foreground watcher service on its own
        // connection; the periodic check remains the fallback),
        // dual-layer crash capture with an in-app Diagnostics
        // surface (never uploaded), an in-app update check
        // against the site versions feed (hand-off only, no
        // self-install), HTML mail opens formatted by default
        // with visibly live links that open externally and a
        // long-press link menu that copies the real URL, folder
        // labels that can no longer collide (nested role folders
        // keep their parent; every row shows its server path),
        // the emerald premium elevation pass, and the
        // accessibility sweep. Desktop twin: 1.1.0.
        // 1.3.1 (2026-12-01): the unlock hardening the estate
        //     audit ordered (E4) — the PIN verifier is Argon2id
        //     now (Bouncy Castle, RFC 9106 second profile; old
        //     salted-SHA-256 verifiers migrate on the next
        //     successful unlock), PIN attempts are throttled
        //     with escalating persisted lockouts, fingerprint
        //     unlock is cryptographic (a BIOMETRIC_STRONG
        //     Keystore wrap whose unwrap is verified before the
        //     app opens; the device credential no longer unlocks
        //     the app), and new PINs are at least 6 digits.
        //     Desktop twin: 1.1.1.
        versionCode = 9
        versionName = "1.3.1"

        buildConfigField("String", "MAIL_HOST", "\"mail.sentinelsafeguard.net\"")
    }

    signingConfigs {
        if (releaseSigningReady) {
            create("release") {
                storeFile = file(signingEnv.getValue("SENTINEL_APP_KEYSTORE")!!)
                storePassword = signingEnv.getValue("SENTINEL_APP_KEYSTORE_PASSWORD")
                keyAlias = signingEnv.getValue("SENTINEL_APP_KEY_ALIAS")
                keyPassword = signingEnv.getValue("SENTINEL_APP_KEY_PASSWORD")
                storeType = "PKCS12"
            }
        }
    }

    buildTypes {
        release {
            // Obfuscation + shrinking for every release build. The
            // keep rules in proguard-rules.pro are deliberate and
            // enumerated; the mapping file R8 emits is archived by
            // CI as a build artifact and is NEVER committed (it is
            // the deobfuscation key for release crash reports).
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (releaseSigningReady) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    packaging {
        resources {
            excludes += listOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/NOTICE.md",
                "META-INF/LICENSE.md",
                "META-INF/INDEX.LIST",
            )
        }
    }
}

val verifyReleaseSigning by tasks.registering {
    group = "verification"
    description = "Fails unless the owner's release signing is fully configured in the environment."
    doLast {
        if (!releaseSigningReady) {
            throw GradleException(
                "No signed Sentinel Mail App build can be made here: the signing environment is not set. " +
                    "Set SENTINEL_APP_KEYSTORE, SENTINEL_APP_KEYSTORE_PASSWORD, " +
                    "SENTINEL_APP_KEY_ALIAS and SENTINEL_APP_KEY_PASSWORD from the owner's " +
                    "custodied keystore secrets, then run the signed task again. Unsigned and " +
                    "debug-signed builds are compile proofs only — never releases."
            )
        }
    }
}

tasks.register("signedRelease") {
    group = "build"
    description = "Builds the signed release APK with the owner's keystore (refuses without it)."
    dependsOn(verifyReleaseSigning, "assembleRelease")
}

tasks.configureEach {
    if (name == "assembleRelease") {
        mustRunAfter(verifyReleaseSigning)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // Mail: Eclipse Angus Mail (Jakarta Mail implementation, MPL/EPL —
    // maintained by the Eclipse Foundation; the family library rule,
    // same version as the Command App's audited mail module).
    implementation("org.eclipse.angus:angus-mail:2.0.3")
    implementation("org.eclipse.angus:angus-activation:2.0.2")

    // On-device security: Keystore-backed encrypted storage + biometrics
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("androidx.biometric:biometric:1.1.0")
    // The PIN verifier's Argon2id (1.3.1): the Aegis-proven
    // Bouncy Castle provider. Pinned in
    // gradle/verification-metadata.xml like every dependency.
    implementation("org.bouncycastle:bcprov-jdk18on:1.77")

    // Periodic new-mail checks
    implementation("androidx.work:work-runtime-ktx:2.9.1")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
}
