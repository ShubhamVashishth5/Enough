package app.minimise.unlock.domain

import java.net.URLEncoder
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.time.Instant
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Time-based one-time codes (RFC 6238) as every authenticator app makes them: HMAC-SHA1, 6 digits, a new
 * code every 30 seconds. The friend keeps the secret in their authenticator; Enough keeps the same secret
 * to check the code they read out.
 */
object Totp {
    const val DIGITS = 6
    const val PERIOD_SECONDS = 30L

    /** 128 bits: short enough to read out (26 characters), far too many to guess or work out from codes. */
    private const val SECRET_BYTES = 16

    /** Codes from one step either side of now count too, for a clock that's a little off or a slow read-out. */
    private const val WINDOW = 1

    private const val BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    /** A new secret, as the setup key an authenticator takes (base32, no padding). */
    fun newSecret(random: SecureRandom = SecureRandom()): String =
        base32(ByteArray(SECRET_BYTES).also(random::nextBytes))

    /** The 30-second step [at] falls in. */
    fun stepAt(at: Instant): Long = Math.floorDiv(at.epochSecond, PERIOD_SECONDS)

    /** The code for [step], with leading zeros. */
    fun code(secret: String, step: Long): String {
        val mac = Mac.getInstance("HmacSHA1").apply { init(SecretKeySpec(base32Decode(secret), "HmacSHA1")) }
        val hash = mac.doFinal(ByteBuffer.allocate(Long.SIZE_BYTES).putLong(step).array())
        val offset = hash.last().toInt() and 0x0f
        val binary = ByteBuffer.wrap(hash, offset, Int.SIZE_BYTES).int and 0x7fffffff
        return (binary % 1_000_000).toString().padStart(DIGITS, '0')
    }

    /**
     * The step whose code [input] is, near [now] and later than [lastUsed], so a code read out once can't
     * skip a second wait. Null when it matches none. Spaces and dashes in [input] don't matter.
     */
    fun matchingStep(secret: String, input: String, now: Instant, lastUsed: Long?): Long? {
        val typed = input.filter { !it.isWhitespace() && it != '-' }
        if (typed.length != DIGITS || !typed.all { it in '0'..'9' }) return null
        val current = stepAt(now)
        return (current - WINDOW..current + WINDOW)
            .filter { lastUsed == null || it > lastUsed }
            .firstOrNull { code(secret, it) == typed }
    }

    /** The setup key in groups of four, to read out or type. */
    fun grouped(secret: String): String = secret.chunked(4).joinToString(" ")

    /** The otpauth link an authenticator reads from a QR code: "Enough: [account]". */
    fun setupUri(secret: String, account: String): String {
        val label = encode(ISSUER) + ":" + encode(account)
        return "otpauth://totp/$label?secret=$secret&issuer=${encode(ISSUER)}&algorithm=SHA1&digits=$DIGITS&period=$PERIOD_SECONDS"
    }

    /** Upper case, ignoring spaces, dashes and padding; null when it isn't a base32 key. */
    fun normaliseSecret(input: String): String? = clean(input).takeIf { it.isNotEmpty() && it.all { c -> c in BASE32 } }

    fun base32(bytes: ByteArray): String {
        val out = StringBuilder()
        var buffer = 0
        var bits = 0
        bytes.forEach { byte ->
            buffer = (buffer shl 8) or (byte.toInt() and 0xff)
            bits += 8
            while (bits >= 5) {
                out.append(BASE32[(buffer shr (bits - 5)) and 0x1f])
                bits -= 5
            }
        }
        if (bits > 0) out.append(BASE32[(buffer shl (5 - bits)) and 0x1f])
        return out.toString()
    }

    fun base32Decode(text: String): ByteArray {
        val key = clean(text)
        require(key.all { it in BASE32 }) { "Not base32" }
        val out = java.io.ByteArrayOutputStream()
        var buffer = 0
        var bits = 0
        key.forEach { char ->
            buffer = (buffer shl 5) or BASE32.indexOf(char)
            bits += 5
            if (bits >= 8) {
                out.write((buffer shr (bits - 8)) and 0xff)
                bits -= 8
            }
        }
        return out.toByteArray()
    }

    private fun clean(input: String): String = input.uppercase().filter { !it.isWhitespace() && it != '-' && it != '=' }

    private fun encode(text: String): String = URLEncoder.encode(text, "UTF-8").replace("+", "%20")

    private const val ISSUER = "Enough"
}
