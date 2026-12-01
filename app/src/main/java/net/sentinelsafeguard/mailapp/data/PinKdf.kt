package net.sentinelsafeguard.mailapp.data

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters

/**
 * The app-lock PIN verifier (1.3.1, audit E4 M-H1 fix — the
 * Aegis pattern, ported): Argon2id via Bouncy Castle, never a
 * bare fast hash. The PIN itself is never stored; what is
 * stored is one versioned verifier string:
 *
 *   v2$argon2id$m=<KiB>,t=<passes>,p=<lanes>$<saltB64>$<hashB64>
 *
 * Parameters travel with the verifier and are validated
 * against floors/ceilings BEFORE any derivation runs, so a
 * tampered stored verifier can neither demand absurd work nor
 * silently weaken itself (the Aegis KdfParams discipline).
 *
 * The derivation profile is RFC 9106's second recommended
 * profile (19 MiB, t=2, p=1) — lighter than Aegis's vault
 * default because this runs at every unlock, including on
 * low-end phones.
 *
 * Legacy verifiers (the pre-1.3.1 salted SHA-256, stored as a
 * bare Base64 digest with the salt in a sibling key) still
 * verify through [verifyLegacy] exactly once: the stores
 * rewrite the verifier in v2 form on the next successful
 * unlock and delete the legacy salt. No forced PIN reset.
 *
 * Pure JVM (java.util.Base64, Bouncy Castle) — shared by the
 * Android and desktop editions, unit-tested on the JVM.
 */
object PinKdf {

    const val MEM_KIB = 19456
    const val TIME_COST = 2
    const val LANES = 1
    const val SALT_BYTES = 16
    const val HASH_BYTES = 32

    // Floors/ceilings, ported from Aegis's KdfParams.
    const val MIN_MEMORY_KIB = 8192
    const val MAX_MEMORY_KIB = 1048576
    const val MIN_TIME_COST = 1
    const val MAX_TIME_COST = 10
    const val MIN_PARALLELISM = 1
    const val MAX_PARALLELISM = 16

    private const val PREFIX = "v2\$argon2id\$"

    fun isV2(verifier: String): Boolean = verifier.startsWith(PREFIX)

    /** A fresh v2 verifier for [pin] (new random salt). */
    fun newVerifier(pin: String): String {
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val hash = derive(pin, salt, MEM_KIB, TIME_COST, LANES)
        val enc = Base64.getEncoder()
        return PREFIX +
            "m=$MEM_KIB,t=$TIME_COST,p=$LANES\$" +
            enc.encodeToString(salt) + "\$" +
            enc.encodeToString(hash)
    }

    /**
     * Verify [pin] against a v2 verifier. Any malformation —
     * bad shape, hostile parameters, bad Base64 — is a refusal,
     * never an exception and never a fallback to weaker math.
     */
    fun verifyV2(pin: String, verifier: String): Boolean {
        val parsed = parse(verifier) ?: return false
        val (params, salt, expected) = parsed
        val actual = try {
            derive(pin, salt, params.first, params.second, params.third)
        } catch (e: Exception) {
            return false
        }
        return MessageDigest.isEqual(actual, expected)
    }

    /** The pre-1.3.1 scheme, kept only so a legacy verifier can
     *  be checked once and migrated: Base64(SHA-256(salt‖pin)). */
    fun legacyVerifier(pin: String, salt: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(salt)
        return Base64.getEncoder().encodeToString(
            digest.digest(pin.toByteArray(Charsets.UTF_8)),
        )
    }

    /** SHA-256 of [bytes] — the biometric lock secret's stored
     *  check value (the secret itself is random, never a PIN). */
    fun sha256(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    private fun derive(
        pin: String,
        salt: ByteArray,
        memKib: Int,
        timeCost: Int,
        lanes: Int,
    ): ByteArray {
        val spec = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withIterations(timeCost)
            .withMemoryAsKB(memKib)
            .withParallelism(lanes)
            .withSalt(salt)
            .build()
        val gen = Argon2BytesGenerator()
        gen.init(spec)
        val out = ByteArray(HASH_BYTES)
        gen.generateBytes(pin.toByteArray(Charsets.UTF_8), out)
        return out
    }

    /** Parse + validate a v2 verifier into
     *  ((memKib, timeCost, lanes), salt, expectedHash). */
    private fun parse(verifier: String): Triple<Triple<Int, Int, Int>, ByteArray, ByteArray>? {
        if (!isV2(verifier)) return null
        val parts = verifier.removePrefix(PREFIX).split('$')
        if (parts.size != 3) return null
        val fields = parts[0].split(',').associate {
            val kv = it.split('=', limit = 2)
            if (kv.size != 2) return null
            kv[0] to kv[1]
        }
        val mem = fields["m"]?.toIntOrNull() ?: return null
        val time = fields["t"]?.toIntOrNull() ?: return null
        val lanes = fields["p"]?.toIntOrNull() ?: return null
        if (mem !in MIN_MEMORY_KIB..MAX_MEMORY_KIB) return null
        if (time !in MIN_TIME_COST..MAX_TIME_COST) return null
        if (lanes !in MIN_PARALLELISM..MAX_PARALLELISM) return null
        val dec = Base64.getDecoder()
        val salt = runCatching { dec.decode(parts[1]) }.getOrNull() ?: return null
        val hash = runCatching { dec.decode(parts[2]) }.getOrNull() ?: return null
        if (salt.size < SALT_BYTES || hash.size != HASH_BYTES) return null
        return Triple(Triple(mem, time, lanes), salt, hash)
    }
}
