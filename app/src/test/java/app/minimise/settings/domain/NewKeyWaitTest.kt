package app.minimise.settings.domain

import app.minimise.apps.domain.AppKind
import app.minimise.core.time.FakeTimeSource
import app.minimise.core.time.plus
import app.minimise.testing.FakeEventLog
import app.minimise.testing.FakeLockPeriod
import app.minimise.testing.FakePendingChangeStore
import app.minimise.testing.FakeSettingsTarget
import app.minimise.unlock.domain.UnlockMethodId
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A new way past a wait waits itself, and only a key of its kind already paired lets it in early. */
class NewKeyWaitTest {
    private val clock = FakeTimeSource()
    private val target = FakeSettingsTarget()
    private val store = FakePendingChangeStore()
    private val delay = object : LoosenDelay {
        override suspend fun current(): Duration = 24.hours
    }
    private val guard = SettingsGuard(target, store, clock, delay, FakeEventLog(), FakeLockPeriod(target))

    private val sticker = AddKey("NFC", "Desk sticker", "aaaa")
    private val wallet = AddKey("NFC", "Transit card", "bbbb")

    private suspend fun lockFor(length: Duration) {
        guard.request(StartLock((clock.now + length).toEpochMilli()))
    }

    @Test
    fun `a new key waits 24 hours, even the first`() = runTest {
        assertEquals(GuardResult.Scheduled(clock.now + 24.hours), guard.request(sticker))
        assertTrue(target.keys.isEmpty())
        clock.advance(24.hours)
        guard.applyDue()
        assertEquals(listOf(sticker), target.keys.values.toList())
    }

    @Test
    fun `pairing a key already paired changes nothing`() = runTest {
        target.keys[1] = sticker
        assertEquals(GuardResult.AppliedNow, guard.request(sticker))
        assertTrue(store.all().isEmpty())
    }

    @Test
    fun `only a physical key already paired lets a new one in early`() = runTest {
        target.keys[1] = sticker
        guard.request(wallet)
        val pending = store.all().single().id
        listOf(UnlockMethodId.TYPING, UnlockMethodId.FRIEND_CODE, UnlockMethodId.EMERGENCY_PASS).forEach { method ->
            assertEquals(GuardResult.Refused(GuardResult.NOT_THIS_WAY), guard.applyNow(pending, method))
        }
        assertEquals(1, target.keys.size)
        assertEquals(GuardResult.AppliedNow, guard.applyNow(pending, UnlockMethodId.QR_KEY))
        assertEquals(2, target.keys.size)
    }

    @Test
    fun `during a lock a new key can't be paired or let in early`() = runTest {
        target.keys[1] = sticker
        guard.request(wallet)
        lockFor(7.days)
        assertTrue(guard.applyNow(store.all().single().id, UnlockMethodId.NFC_KEY) is GuardResult.Refused)
        assertTrue(guard.request(AddKey("QR", "Printed code", "cccc")) is GuardResult.Refused)
        assertEquals(1, target.keys.size)
    }

    @Test
    fun `a new friend key waits, and only a code from the one paired now lets it in early`() = runTest {
        target.friendKey = 1
        target.waitingAuthenticators += 2
        assertEquals(GuardResult.Scheduled(clock.now + 24.hours), guard.request(SetFriendKey(2)))
        val pending = store.all().single().id
        listOf(UnlockMethodId.TYPING, UnlockMethodId.NFC_KEY, UnlockMethodId.QR_KEY).forEach { method ->
            assertEquals(GuardResult.Refused(GuardResult.NOT_THIS_WAY), guard.applyNow(pending, method))
        }
        assertEquals(1L, target.friendKey)
        assertEquals(GuardResult.AppliedNow, guard.applyNow(pending, UnlockMethodId.FRIEND_CODE))
        assertEquals(2L, target.friendKey)
    }

    @Test
    fun `removing the friend key applies at once, even during a lock, and drops a new one waiting`() = runTest {
        target.friendKey = 1
        target.waitingAuthenticators += 2
        guard.request(SetFriendKey(2))
        lockFor(30.days)
        assertEquals(GuardResult.AppliedNow, guard.request(RemoveFriendKey))
        assertNull(target.friendKey)
        assertTrue(store.all().isEmpty())
        clock.advance(31.days)
        guard.applyDue()
        assertNull(target.friendKey)
    }

    @Test
    fun `every other change can still be skipped any of the usual ways`() = runTest {
        target.kinds["insta"] = AppKind.VAULT
        guard.request(SetAppKind("insta", AppKind.TOOL))
        assertEquals(GuardResult.AppliedNow, guard.applyNow(store.all().single().id, UnlockMethodId.TYPING))
        assertEquals(SKIP_METHODS, SetBudget(90).skippableBy)
        assertFalse(UnlockMethodId.TYPING in sticker.skippableBy)
    }

    @Test
    fun `a new key can be stored as a pending change and logged`() {
        val json = Json.encodeToString(SettingChange.serializer(), sticker)
        assertEquals("""{"type":"add_key","keyType":"NFC","label":"Desk sticker","secretHash":"aaaa"}""", json)
        assertEquals(sticker, Json.decodeFromString(SettingChange.serializer(), json))
    }

    @Test
    fun `friend key changes keep their stored names and share one key`() {
        val json = Json
        val set = json.encodeToString(SettingChange.serializer(), SetFriendKey(7))
        assertEquals("""{"type":"set_friend_key","authenticatorId":7}""", set)
        assertEquals(SetFriendKey(7), json.decodeFromString(SettingChange.serializer(), set))
        val remove = json.encodeToString(SettingChange.serializer(), RemoveFriendKey)
        assertEquals(RemoveFriendKey, json.decodeFromString(SettingChange.serializer(), remove))
        assertEquals(SetFriendKey(7).key, RemoveFriendKey.key)
    }
}
