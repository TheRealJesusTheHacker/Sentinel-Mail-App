package net.sentinelsafeguard.mailapp.data

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import java.io.File
import java.io.FileOutputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Biometric unlock that is cryptographic, not cosmetic
 * (1.3.1, audit E4 M-H2 fix — a close port of Aegis's
 * BiometricVault, adapted from "wrap the vault key" to "wrap
 * a dedicated lock secret": this app has no vault key; its
 * credential store stays EncryptedSharedPreferences).
 *
 * How it works:
 * - A Keystore AES-256-GCM key that requires BIOMETRIC_STRONG
 *   authentication for every use and is invalidated when a new
 *   biometric is enrolled on the device.
 * - Enrolment (offered right after a successful PIN unlock):
 *   a random 32-byte lock secret is wrapped under that key
 *   inside a BiometricPrompt CryptoObject; the sealed blob
 *   lives in app-private storage and the secret's SHA-256
 *   lives in the secure store as the check value.
 * - Unlock: the prompt carries the decrypt cipher as its
 *   CryptoObject, so the system only releases the key after a
 *   real strong-biometric authentication; the unwrapped secret
 *   must then match the stored hash (constant-time compare)
 *   before the app opens. A UI-state flip alone opens nothing.
 * - If the key is permanently invalidated (new fingerprint
 *   enrolled) or the blob is damaged, the path disables itself
 *   and the PIN remains the way in — never a brick, never a
 *   silent pass.
 *
 * This class only prepares and consumes ciphers; the prompt
 * itself is shown by the platform seam (Platform.kt), which is
 * where androidx.biometric lives in this app.
 */
class BiometricKeyVault(
    context: Context,
    private val store: SecureStore,
) {

    private val appContext = context.applicationContext
    private val blobFile: File get() = File(appContext.filesDir, BLOB_NAME)

    /** True when a wrapped secret exists and its key loads —
     *  the lock screen prompts with a CryptoObject only then. */
    fun wrapReady(): Boolean =
        store.biometricSecretHash != null && blobFile.isFile && loadKey() != null

    /** Begin enrolment: a fresh key + an encrypt cipher for the
     *  prompt's CryptoObject. Throws on platform failure; the
     *  caller treats any throw as "enrolment not available". */
    fun enrollmentCipher(): Cipher {
        val key = createKey()
        return Cipher.getInstance(TRANSFORM).apply {
            init(Cipher.ENCRYPT_MODE, key)
        }
    }

    /** Finish enrolment after the prompt authenticated the
     *  cipher: seal a fresh random lock secret and store the
     *  blob + check hash. Returns false on any failure (the
     *  caller simply proceeds with the PIN unlock). */
    fun completeEnrollment(cipher: Cipher): Boolean = try {
        val secret = ByteArray(SECRET_BYTES).also { SecureRandom().nextBytes(it) }
        val sealed = cipher.doFinal(secret)
        val enc = Base64.getEncoder()
        writeBlob(enc.encodeToString(cipher.iv) + ":" + enc.encodeToString(sealed))
        store.biometricSecretHash = enc.encodeToString(PinKdf.sha256(secret))
        true
    } catch (e: Exception) {
        false
    }

    /** The decrypt cipher for the unlock prompt's CryptoObject,
     *  or null when the wrap is gone, damaged, or its key was
     *  invalidated (in which case the wrap disables itself). */
    fun unlockCipher(): Cipher? {
        val parts = readBlobParts() ?: return null
        val key = loadKey() ?: run {
            disable()
            return null
        }
        return try {
            Cipher.getInstance(TRANSFORM).apply {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, parts.first))
            }
        } catch (e: KeyPermanentlyInvalidatedException) {
            disable()
            null
        } catch (e: Exception) {
            null
        }
    }

    /** After the prompt authenticated the cipher: unwrap and
     *  compare against the stored check hash, constant-time. */
    fun verifyUnlock(cipher: Cipher): Boolean {
        val parts = readBlobParts() ?: return false
        val expectedB64 = store.biometricSecretHash ?: return false
        val expected = runCatching { Base64.getDecoder().decode(expectedB64) }
            .getOrNull() ?: return false
        val secret = try {
            cipher.doFinal(parts.second)
        } catch (e: Exception) {
            return false
        }
        return MessageDigest.isEqual(PinKdf.sha256(secret), expected)
    }

    /** Turn the wrap off: blob, check hash, and Keystore key. */
    fun disable() {
        try {
            blobFile.delete()
        } catch (e: Exception) {
            // best effort
        }
        store.biometricSecretHash = null
        try {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (ks.containsAlias(ALIAS)) ks.deleteEntry(ALIAS)
        } catch (e: Exception) {
            // best effort
        }
    }

    private fun readBlobParts(): Pair<ByteArray, ByteArray>? {
        val text = try {
            blobFile.readText(Charsets.US_ASCII)
        } catch (e: Exception) {
            return null
        }
        val parts = text.split(":")
        if (parts.size != 2) {
            disable()
            return null
        }
        val dec = Base64.getDecoder()
        val iv = runCatching { dec.decode(parts[0]) }.getOrNull()
        val sealed = runCatching { dec.decode(parts[1]) }.getOrNull()
        if (iv == null || sealed == null) {
            disable()
            return null
        }
        return iv to sealed
    }

    /** Atomic blob write (temp + sync + rename, the Aegis
     *  pattern): the old blob or the new one, never half of
     *  either. */
    private fun writeBlob(blob: String) {
        val tmp = File(appContext.filesDir, "$BLOB_NAME.tmp")
        try {
            FileOutputStream(tmp).use { out ->
                out.write(blob.toByteArray(Charsets.US_ASCII))
                out.flush()
                out.fd.sync()
            }
            if (!tmp.renameTo(blobFile)) throw IllegalStateException("rename")
        } catch (e: Exception) {
            try {
                tmp.delete()
            } catch (ignored: Exception) {
            }
            throw e
        }
    }

    private fun createKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (ks.containsAlias(ALIAS)) ks.deleteEntry(ALIAS)
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val builder = KeyGenParameterSpec.Builder(
            ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setInvalidatedByBiometricEnrollment(true)
        if (Build.VERSION.SDK_INT >= 30) {
            builder.setUserAuthenticationRequired(true)
            builder.setUserAuthenticationParameters(
                0, KeyProperties.AUTH_BIOMETRIC_STRONG,
            )
        } else {
            // -1: authentication required for every use of the key.
            @Suppress("DEPRECATION")
            builder.setUserAuthenticationValidityDurationSeconds(-1)
            builder.setUserAuthenticationRequired(true)
        }
        gen.init(builder.build())
        return gen.generateKey()
    }

    private fun loadKey(): SecretKey? = try {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        ks.getKey(ALIAS, null) as? SecretKey
    } catch (e: Exception) {
        null
    }

    companion object {
        private const val ALIAS = "mail.unlock.wrap.v1"
        private const val BLOB_NAME = "biometric_unlock.blob"
        private const val TRANSFORM = "AES/GCM/NoPadding"
        private const val SECRET_BYTES = 32
    }
}
