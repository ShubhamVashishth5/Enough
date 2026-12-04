package app.minimise.unlock.domain

import java.security.SecureRandom
import java.time.Instant
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TotpTest {
    /** The SHA-1 key of RFC 6238's test vectors: the ASCII bytes of "12345678901234567890". */
    private val rfcSecret = Totp.base32("12345678901234567890".toByteArray())

    @Test
    fun `codes match RFC 6238's test vectors`() {
        // The RFC gives 8 digits; authenticators show the last 6.
        mapOf(
            59L to "287082",
            1_111_111_109L to "081804",
            1_111_111_111L to "050471",
            1_234_567_890L to "005924",
            2_000_000_000L to "279037",
            20_000_000_000L to "353130",
        ).forEach { (seconds, code) ->
            assertEquals(code, Totp.code(rfcSecret, Totp.stepAt(Instant.ofEpochSecond(seconds))))
        }
    }

    @Test
    fun `base32 matches RFC 4648, both ways`() {
        mapOf("" to "", "f" to "MY", "fo" to "MZXQ", "foo" to "MZXW6", "foob" to "MZXW6YQ", "fooba" to "MZXW6YTB", "foobar" to "MZXW6YTBOI")
            .forEach { (text, encoded) ->
                assertEquals(encoded, Totp.base32(text.toByteArray()))
                assertArrayEquals(text.toByteArray(), Totp.base32Decode(encoded))
            }
        assertEquals(rfcSecret, Totp.base32(Totp.base32Decode(rfcSecret.lowercase().chunked(4).joinToString(" ") + "====")))
    }

    @Test
    fun `a new secret is 128 random bits, 26 characters an authenticator takes`() {
        val secret = Totp.newSecret(SecureRandom())
        assertEquals(26, secret.length)
        assertEquals(16, Totp.base32Decode(secret).size)
        assertEquals(secret, Totp.normaliseSecret(secret))
        assertNotEquals(secret, Totp.newSecret(SecureRandom()))
    }

    @Test
    fun `a code matches its own step and one either side, never an older used one`() {
        val now = Instant.ofEpochSecond(1_111_111_111L)
        val step = Totp.stepAt(now)
        assertEquals(step, Totp.matchingStep(rfcSecret, "050471", now, lastUsed = null))
        assertEquals(step - 1, Totp.matchingStep(rfcSecret, Totp.code(rfcSecret, step - 1), now, lastUsed = null))
        assertEquals(step + 1, Totp.matchingStep(rfcSecret, Totp.code(rfcSecret, step + 1), now, lastUsed = null))
        assertNull(Totp.matchingStep(rfcSecret, Totp.code(rfcSecret, step - 2), now, lastUsed = null))
        assertNull(Totp.matchingStep(rfcSecret, "050471", now, lastUsed = step))
        assertEquals(step, Totp.matchingStep(rfcSecret, "050 471", now, lastUsed = step - 1))
        assertNull(Totp.matchingStep(rfcSecret, "05047", now, lastUsed = null))
        assertNull(Totp.matchingStep(rfcSecret, "O50471", now, lastUsed = null))
    }

    @Test
    fun `the setup link and the grouped key are what authenticators and people read`() {
        val secret = "JBSWY3DPEHPK3PXPJBSWY3DPEH"
        assertEquals(
            "otpauth://totp/Enough:Friend%20key?secret=JBSWY3DPEHPK3PXPJBSWY3DPEH&issuer=Enough&algorithm=SHA1&digits=6&period=30",
            Totp.setupUri(secret, "Friend key"),
        )
        assertEquals("JBSW Y3DP EHPK 3PXP JBSW Y3DP EH", Totp.grouped(secret))
        assertNull(Totp.normaliseSecret("not base32: 0189"))
        assertTrue(Totp.stepAt(Instant.ofEpochSecond(-1)) < 0)
    }
}
