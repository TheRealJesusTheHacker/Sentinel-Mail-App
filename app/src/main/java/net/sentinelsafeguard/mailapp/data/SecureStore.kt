package net.sentinelsafeguard.mailapp.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.security.MessageDigest

/**
 * The only home for secrets on the device (family pattern, ported
 * from the Command App's SecureStore): the mailbox address and
 * password, and the app-lock PIN verifier, in Android
 * Keystore-backed encrypted storage. This file's preferences are
 * excluded from every backup and device transfer by
 * res/xml/data_extraction_rules.xml and res/xml/backup_rules.xml.
 * Nothing here is ever logged.
 *
 * The PIN itself is never stored — only an Argon2id verifier
 * ([PinKdf]), checked under [PinThrottle]. Pre-1.3.1 salted
 * SHA-256 verifiers verify once and are migrated on the next
 * successful unlock.
 */
class SecureStore(context: Context) : SecureStoreApi {

    private val appContext = context.applicationContext

    private val prefs: SharedPreferences = run {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            FILE_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    override var accountAddress: String?
        get() = prefs.getString(KEY_ACCOUNT_ADDRESS, null)
        set(value) = putOrRemove(KEY_ACCOUNT_ADDRESS, value)

    override var mailPassword: String?
        get() = prefs.getString(KEY_MAIL_PASSWORD, null)
        set(value) = putOrRemove(KEY_MAIL_PASSWORD, value)

    /** Advanced server overrides (blank = the verified defaults). */
    override var serverHost: String?
        get() = prefs.getString(KEY_SERVER_HOST, null)
        set(value) = putOrRemove(KEY_SERVER_HOST, value)

    override var imapPort: Int
        get() = prefs.getInt(KEY_IMAP_PORT, 0)
        set(value) = prefs.edit().putInt(KEY_IMAP_PORT, value).apply()

    override var smtpPort: Int
        get() = prefs.getInt(KEY_SMTP_PORT, 0)
        set(value) = prefs.edit().putInt(KEY_SMTP_PORT, value).apply()

    override val hasAccount: Boolean
        get() = !accountAddress.isNullOrBlank() && !mailPassword.isNullOrBlank()

    // ---- app lock PIN (Argon2id verifier only, throttled) ----

    override fun setPin(pin: String) {
        prefs.edit()
            .putString(KEY_PIN_VERIFIER, PinKdf.newVerifier(pin))
            .remove(KEY_PIN_SALT)
            .apply()
        saveThrottle(PinThrottle.State())
    }

    override fun checkPin(pin: String): Boolean {
        val now = System.currentTimeMillis()
        val throttle = loadThrottle()
        // During a lockout the PIN is not even checked — the
        // correct PIN waits too, and the attempt changes nothing.
        if (PinThrottle.isLocked(throttle, now)) return false
        val verifier = prefs.getString(KEY_PIN_VERIFIER, null) ?: return false
        val ok = if (PinKdf.isV2(verifier)) {
            PinKdf.verifyV2(pin, verifier)
        } else {
            checkLegacyPin(pin, verifier)
        }
        saveThrottle(
            if (ok) PinThrottle.onSuccess(throttle)
            else PinThrottle.onFailure(throttle, now),
        )
        return ok
    }

    /** A pre-1.3.1 verifier (bare salted SHA-256, salt in the
     *  sibling key): verify once; on success rewrite in v2 form
     *  and delete the legacy salt. On failure nothing changes. */
    private fun checkLegacyPin(pin: String, expected: String): Boolean {
        val saltB64 = prefs.getString(KEY_PIN_SALT, null) ?: return false
        val salt = runCatching {
            java.util.Base64.getDecoder().decode(saltB64)
        }.getOrNull() ?: return false
        val matches = MessageDigest.isEqual(
            PinKdf.legacyVerifier(pin, salt).toByteArray(Charsets.UTF_8),
            expected.toByteArray(Charsets.UTF_8),
        )
        if (matches) {
            prefs.edit()
                .putString(KEY_PIN_VERIFIER, PinKdf.newVerifier(pin))
                .remove(KEY_PIN_SALT)
                .apply()
        }
        return matches
    }

    override fun pinRetryAfterMs(): Long =
        PinThrottle.retryAfterMs(loadThrottle(), System.currentTimeMillis())

    override val hasPin: Boolean get() = prefs.contains(KEY_PIN_VERIFIER)

    override fun clearPin() {
        prefs.edit()
            .remove(KEY_PIN_SALT)
            .remove(KEY_PIN_VERIFIER)
            .remove(KEY_PIN_FAIL_COUNT)
            .remove(KEY_PIN_LOCKOUT_LEVEL)
            .remove(KEY_PIN_LOCKOUT_UNTIL)
            .apply()
        // The biometric wrap was enrolled under this PIN lock;
        // it dies with the PIN (blob, check hash, Keystore key).
        BiometricKeyVault(appContext, this).disable()
    }

    private fun loadThrottle(): PinThrottle.State = PinThrottle.State(
        failCount = prefs.getInt(KEY_PIN_FAIL_COUNT, 0),
        lockoutLevel = prefs.getInt(KEY_PIN_LOCKOUT_LEVEL, 0),
        lockoutUntilMs = prefs.getLong(KEY_PIN_LOCKOUT_UNTIL, 0L),
    )

    private fun saveThrottle(state: PinThrottle.State) {
        prefs.edit()
            .putInt(KEY_PIN_FAIL_COUNT, state.failCount)
            .putInt(KEY_PIN_LOCKOUT_LEVEL, state.lockoutLevel)
            .putLong(KEY_PIN_LOCKOUT_UNTIL, state.lockoutUntilMs)
            .apply()
    }

    /** The biometric wrap's check value (the SHA-256 of the
     *  random lock secret, Base64) — [BiometricKeyVault] owns
     *  the lifecycle; the secret itself is never stored. */
    var biometricSecretHash: String?
        get() = prefs.getString(KEY_BIOMETRIC_SECRET_HASH, null)
        set(value) = putOrRemove(KEY_BIOMETRIC_SECRET_HASH, value)

    /** Sign-out wipes every secret this store holds. */
    override fun clearAll() {
        prefs.edit().clear().apply()
    }

    private fun putOrRemove(key: String, value: String?) {
        prefs.edit().apply {
            if (value.isNullOrBlank()) remove(key) else putString(key, value)
        }.apply()
    }

    companion object {
        const val FILE_NAME = "sentinel_mail_secure_store"
        private const val KEY_ACCOUNT_ADDRESS = "account_address"
        private const val KEY_MAIL_PASSWORD = "mail_password"
        private const val KEY_SERVER_HOST = "server_host"
        private const val KEY_IMAP_PORT = "imap_port"
        private const val KEY_SMTP_PORT = "smtp_port"
        private const val KEY_PIN_SALT = "pin_salt"
        private const val KEY_PIN_VERIFIER = "pin_verifier"
        private const val KEY_PIN_FAIL_COUNT = "pin_fail_count"
        private const val KEY_PIN_LOCKOUT_LEVEL = "pin_lockout_level"
        private const val KEY_PIN_LOCKOUT_UNTIL = "pin_lockout_until"
        private const val KEY_BIOMETRIC_SECRET_HASH = "biometric_secret_hash"
    }
}
