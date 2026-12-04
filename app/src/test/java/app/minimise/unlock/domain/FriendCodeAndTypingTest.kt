package app.minimise.unlock.domain

import app.minimise.core.Defaults
import app.minimise.core.time.FakeTimeSource
import java.time.Instant
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FriendCodeAndTypingTest {
    private class FakeCodes : FriendCodeRepository {
        val hashes = mutableMapOf<String, Boolean>() // hash -> used

        override val unused: Flow<Int> = MutableStateFlow(0)

        override suspend fun unusedCount(): Int = hashes.count { !it.value }

        override suspend fun replaceAll(hashes: List<String>) {
            this.hashes.clear()
            hashes.forEach { this.hashes[it] = false }
        }

        override suspend fun spend(hash: String): Boolean {
            if (hashes[hash] != false) return false
            hashes[hash] = true
            return true
        }
    }

    private class FakeAuthenticators : FriendAuthenticatorRepository {
        val rows = mutableMapOf<Long, FriendAuthenticator>()
        private var nextId = 1L

        override val paired: Flow<Boolean> = MutableStateFlow(false)

        override suspend fun active(): FriendAuthenticator? = rows.values.firstOrNull { it.active }

        override suspend fun get(id: Long): FriendAuthenticator? = rows[id]

        override suspend fun addWaiting(secret: String): Long {
            rows.values.removeAll { !it.active }
            return nextId++.also { rows[it] = FriendAuthenticator(it, secret, active = false) }
        }

        override suspend fun activate(id: Long) {
            val row = rows[id] ?: return
            rows.clear()
            rows[id] = row.copy(active = true)
        }

        override suspend fun deleteAll() = rows.clear()

        override suspend fun markUsed(id: Long, step: Long): Boolean {
            val row = rows[id]?.takeIf { it.active && (it.lastUsedStep == null || it.lastUsedStep < step) } ?: return false
            rows[id] = row.copy(lastUsedStep = step)
            return true
        }

        override suspend fun setWrongTries(id: Long, tries: Int, at: Instant?) {
            rows[id]?.let { rows[id] = it.copy(wrongTries = tries, lastWrongAt = at) }
        }
    }

    private val clock = FakeTimeSource()
    private val codes = FakeCodes()
    private val authenticators = FakeAuthenticators()
    private val method = FriendCodeMethod(authenticators, codes, clock)
    private val secret = "JBSWY3DPEHPK3PXPJBSWY3DPEH"

    private suspend fun pair(): FriendAuthenticator {
        val id = authenticators.addWaiting(secret)
        authenticators.activate(id)
        return authenticators.active()!!
    }

    private fun codeNow(): String = Totp.code(secret, Totp.stepAt(clock.now()))

    @Test
    fun `the code the friend's app shows now skips a wait, once`() = runTest {
        pair()
        assertTrue(method.isAvailable())
        assertNull(method.usesLeft())
        val code = codeNow()
        assertEquals(FriendCheck.Right, method.check(code.chunked(3).joinToString(" ")))
        assertEquals(FriendCheck.Wrong, method.check(code))
    }

    @Test
    fun `a code from just before or after counts, an older one doesn't`() = runTest {
        pair()
        val step = Totp.stepAt(clock.now())
        assertEquals(FriendCheck.Right, method.check(Totp.code(secret, step + 1)))
        // A step older than the last one used can't be used either.
        assertEquals(FriendCheck.Wrong, method.check(Totp.code(secret, step)))
        clock.advance(2.minutes)
        assertEquals(FriendCheck.Wrong, method.check(Totp.code(secret, step + 1)))
    }

    @Test
    fun `a code from a new pairing still waiting doesn't count`() = runTest {
        authenticators.addWaiting(secret)
        assertFalse(method.isAvailable())
        assertEquals(FriendCheck.Wrong, method.check(codeNow()))
    }

    @Test
    fun `too many wrong codes pause checking for an hour, even for the right code`() = runTest {
        pair()
        repeat(Defaults.FRIEND_KEY_WRONG_TRIES - 1) { assertEquals(FriendCheck.Wrong, method.check("000000")) }
        val paused = method.check("000000")
        assertEquals(FriendCheck.TooMany(clock.now() + java.time.Duration.ofHours(1)), paused)
        clock.advance(59.minutes)
        assertTrue(method.check(codeNow()) is FriendCheck.TooMany)
        clock.advance(1.minutes)
        assertEquals(FriendCheck.Right, method.check(codeNow()))
        assertEquals(0, authenticators.active()!!.wrongTries)
    }

    @Test
    fun `wrong codes far apart don't add up to a pause`() = runTest {
        pair()
        repeat(Defaults.FRIEND_KEY_WRONG_TRIES * 2) {
            assertEquals(FriendCheck.Wrong, method.check("000000"))
            clock.advance(61.minutes)
        }
    }

    @Test
    fun `codes that aren't six digits never match`() = runTest {
        pair()
        val code = codeNow()
        assertEquals(FriendCheck.Wrong, method.check(code.dropLast(1)))
        assertEquals(FriendCheck.Wrong, method.check(code + "0"))
        assertEquals(FriendCheck.Wrong, method.check("abcdef"))
    }

    @Test
    fun `one-time codes from before work until an authenticator is paired`() = runTest {
        codes.replaceAll(listOf(FriendCodes.hashOf("K7QM-4XPA"), FriendCodes.hashOf("AAAA-BBBB")))
        assertTrue(method.isAvailable())
        assertEquals(2, method.usesLeft())
        assertTrue(method.verify(" k7qm 4xpa "))
        assertFalse(method.verify("K7QM-4XPA"))
        pair()
        // While an authenticator is paired only its codes count; the target throws the old ones away.
        assertFalse(method.verify("AAAA-BBBB"))
        assertNull(method.usesLeft())
    }

    @Test
    fun `a wrong or empty one-time code is refused`() = runTest {
        codes.replaceAll(listOf(FriendCodes.hashOf("AAAA-BBBB")))
        assertFalse(method.verify("AAAA-BBBC"))
        assertFalse(method.verify(" - "))
        assertEquals(1, method.usesLeft())
    }

    @Test
    fun `nothing to check with no friend key`() = runTest {
        assertFalse(method.isAvailable())
        assertEquals(FriendCheck.Wrong, method.check("123456"))
    }

    @Test
    fun `a passage is long enough and made of the words`() {
        val words = listOf("apple", "river", "window")
        val passage = TypingPenance.passage(words, length = 300, random = kotlin.random.Random(3))
        assertTrue(passage.length >= 300)
        assertTrue(passage.split(' ').all { it in words })
    }

    @Test
    fun `typing one key at a time is accepted, pasting is not`() {
        assertTrue(TypingPenance.accepts("app", "appl"))
        assertTrue(TypingPenance.accepts("apple", "ap"))
        assertFalse(TypingPenance.accepts("", "apple river"))
    }

    @Test
    fun `progress counts the right characters from the start`() {
        assertEquals(3, TypingPenance.correctSoFar("apple", "appx"))
        assertTrue(TypingPenance.isDone("apple", "apple"))
        assertFalse(TypingPenance.isDone("apple", "Apple"))
    }
}
