package net.sentinelsafeguard.mailapp

import java.security.MessageDigest
import java.util.Base64
import net.sentinelsafeguard.mailapp.data.PinKdf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The 1.3.1 PIN verifier: Argon2id round-trip, the legacy
 *  salted-SHA-256 scheme pinned to its exact historical bytes
 *  (so the stores' one-time migration checks the right thing),
 *  and hostile-parameter refusal. */
class PinKdfTest {

    @Test
    fun v2RoundTripVerifies() {
        val verifier = PinKdf.newVerifier("123456")
        assertTrue(PinKdf.isV2(verifier))
        assertTrue(PinKdf.verifyV2("123456", verifier))
    }

    @Test
    fun v2RejectsWrongPin() {
        val verifier = PinKdf.newVerifier("123456")
        assertFalse(PinKdf.verifyV2("123457", verifier))
        assertFalse(PinKdf.verifyV2("", verifier))
        assertFalse(PinKdf.verifyV2("1234567", verifier))
    }

    @Test
    fun v2SaltsDifferPerVerifier() {
        val a = PinKdf.newVerifier("123456")
        val b = PinKdf.newVerifier("123456")
        assertNotEquals(a, b)
        assertTrue(PinKdf.verifyV2("123456", a))
        assertTrue(PinKdf.verifyV2("123456", b))
    }

    @Test
    fun legacySchemeMatchesHistoricalBytes() {
        // The pre-1.3.1 store wrote Base64(SHA-256(salt‖pin))
        // with a 16-byte salt in the sibling key. Recompute it
        // independently here: the migration path must recognize
        // exactly this shape, nothing else.
        val salt = ByteArray(16) { it.toByte() }
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(salt)
        val expected = Base64.getEncoder().encodeToString(
            digest.digest("9876".toByteArray(Charsets.UTF_8)),
        )
        assertEquals(expected, PinKdf.legacyVerifier("9876", salt))
        assertFalse(PinKdf.isV2(expected))
        assertFalse(PinKdf.verifyV2("9876", expected))
    }

    @Test
    fun hostileParametersAreRefused() {
        val good = PinKdf.newVerifier("123456")
        val parts = good.removePrefix("v2\$argon2id\$").split('$')
        assertEquals(3, parts.size)
        // Memory above the ceiling (a tampered verifier trying
        // to demand absurd work) and below the floor (a tampered
        // verifier trying to weaken itself) both refuse.
        val tooBig = "v2\$argon2id\$m=2097152,t=2,p=1\$${parts[1]}\$${parts[2]}"
        val tooSmall = "v2\$argon2id\$m=1024,t=2,p=1\$${parts[1]}\$${parts[2]}"
        val badTime = "v2\$argon2id\$m=19456,t=99,p=1\$${parts[1]}\$${parts[2]}"
        val badLanes = "v2\$argon2id\$m=19456,t=2,p=64\$${parts[1]}\$${parts[2]}"
        assertFalse(PinKdf.verifyV2("123456", tooBig))
        assertFalse(PinKdf.verifyV2("123456", tooSmall))
        assertFalse(PinKdf.verifyV2("123456", badTime))
        assertFalse(PinKdf.verifyV2("123456", badLanes))
    }

    @Test
    fun malformedVerifiersAreRefused() {
        assertFalse(PinKdf.verifyV2("123456", ""))
        assertFalse(PinKdf.verifyV2("123456", "v2\$argon2id\$"))
        assertFalse(PinKdf.verifyV2("123456", "v2\$argon2id\$m=19456,t=2,p=1\$!!\$!!"))
        assertFalse(PinKdf.verifyV2("123456", "v2\$argon2id\$x=1\$AAAA\$AAAA"))
        assertFalse(PinKdf.verifyV2("123456", "not a verifier"))
    }

    @Test
    fun tamperedHashIsRefused() {
        val good = PinKdf.newVerifier("123456")
        // Flip the verifier's final Base64 character: the
        // derived key must no longer match.
        val flipped = good.dropLast(1) + if (good.last() == 'A') 'B' else 'A'
        assertFalse(PinKdf.verifyV2("123456", flipped))
    }
}
