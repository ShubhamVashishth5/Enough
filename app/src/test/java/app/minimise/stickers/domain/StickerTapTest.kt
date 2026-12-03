package app.minimise.stickers.domain

import app.minimise.core.Defaults
import app.minimise.core.prefs.Settings
import app.minimise.core.time.DayBoundary
import app.minimise.core.time.FakeTimeSource
import app.minimise.keys.domain.KeyRepository
import app.minimise.keys.domain.KeySecrets
import app.minimise.keys.domain.KeyType
import app.minimise.keys.domain.PhysicalKey
import app.minimise.modes.domain.ManualPick
import app.minimise.modes.domain.Mode
import app.minimise.modes.domain.ModeLength
import app.minimise.modes.domain.ModeRepository
import app.minimise.modes.domain.ModeTimeline
import app.minimise.modes.domain.ModeValues
import app.minimise.modes.domain.manualPickAt
import app.minimise.settings.domain.Direction
import app.minimise.settings.domain.LockPeriod
import app.minimise.settings.domain.LoosenDelay
import app.minimise.settings.domain.SetManualMode
import app.minimise.settings.domain.SettingChange
import app.minimise.settings.domain.SettingsGuard
import app.minimise.settings.domain.SettingsTarget
import app.minimise.testing.FakeEventLog
import app.minimise.testing.FakePendingChangeStore
import app.minimise.testing.FakeSettingsStore
import app.minimise.usage.domain.EventType
import java.time.Instant
import java.time.LocalTime
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.toJavaDuration
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StickerTapTest {
    private val base = ModeValues(45.minutes, Defaults.WAIT_STEPS, allowlist = null)
    private val work = Mode(1, "Work", ModeValues(20.minutes, Defaults.WAIT_STEPS.map { it * 2 }, null), schedule = null, presetKey = "work")
    private val loose = Mode(5, "Loose", ModeValues(90.minutes, Defaults.WAIT_STEPS, null), schedule = null)

    private val deskId = byteArrayOf(4, 1, 2, 3)
    private val bedId = byteArrayOf(4, 9, 9, 9)

    /** 2026-01-15 12:00 UTC; usage days start at 04:00. */
    private val clock = FakeTimeSource()
    private val settings = FakeSettingsStore(Settings())
    private val events = FakeEventLog()
    private val modes = FakeModes(listOf(work, loose))
    private val keys = FakeKeys()
    private val stickers = FakeStickers(
        listOf(
            ModeSticker(1, "Desk", KeySecrets.hashOf(deskId), work.id, ModeLength.ForHours(2)),
            ModeSticker(2, "Bed", KeySecrets.hashOf(bedId), loose.id, ModeLength.UntilReset),
        ),
    )
    private var lockedUntil: Instant? = null
    private val guard = SettingsGuard(
        target = ModeTarget(),
        store = FakePendingChangeStore(),
        timeSource = clock,
        loosenDelay = object : LoosenDelay {
            override suspend fun current(): Duration = 24.hours
        },
        eventLog = events,
        lockPeriod = object : LockPeriod {
            override suspend fun lockedUntil(): Instant? = this@StickerTapTest.lockedUntil
        },
    )
    private val tap = StickerTap(stickers, modes, keys, settings, guard, clock, DayBoundary(clock))

    private fun later(duration: Duration): Instant = clock.now.plus(duration.toJavaDuration())

    @Test
    fun `a stricter mode starts at once, for the sticker's length`() = runTest {
        assertEquals(TapOutcome.Started("Work", later(2.hours)), tap.tap(deskId))
        assertEquals(ManualPick(work.id, later(2.hours)), settings.state.value.manualPickAt(clock.now))
        val data = events.events.value.single { it.type == EventType.SETTING_CHANGED }.data.orEmpty()
        assertTrue(data, """"source":"sticker"""" in data)
    }

    @Test
    fun `tapping it again shows how long is left`() = runTest {
        tap.tap(deskId)
        clock.advance(30.minutes)
        assertEquals(TapOutcome.AlreadyOn("Work", clock.now.plus(90.minutes.toJavaDuration())), tap.tap(deskId))
        assertEquals(work.id, settings.state.value.manualModeId)
    }

    @Test
    fun `a looser mode waits, and tapping again doesn't start the wait over`() = runTest {
        val applyAt = later(24.hours)
        assertEquals(TapOutcome.Waiting("Loose", applyAt), tap.tap(bedId))
        assertNull(settings.state.value.manualModeId)
        clock.advance(1.hours)
        assertEquals(TapOutcome.Waiting("Loose", applyAt), tap.tap(bedId))
    }

    @Test
    fun `a sticker that's also the physical key ends its mode at once`() = runTest {
        keys.list.value = listOf(PhysicalKey(1, KeyType.NFC, "Desk", KeySecrets.hashOf(deskId)))
        tap.tap(deskId)
        assertEquals(TapOutcome.Ended("Work"), tap.tap(deskId))
        assertNull(settings.state.value.manualPickAt(clock.now))
        val ended = events.events.value.last { it.type == EventType.SETTING_CHANGED }.data.orEmpty()
        assertTrue(ended, """"method":"NFC_KEY"""" in ended && """"source":"sticker"""" in ended)
    }

    @Test
    fun `during a lock period the key sticker can't end the mode`() = runTest {
        keys.list.value = listOf(PhysicalKey(1, KeyType.NFC, "Desk", KeySecrets.hashOf(deskId)))
        tap.tap(deskId)
        lockedUntil = later(7.days)
        assertEquals(TapOutcome.CantEnd("Work", lockedUntil), tap.tap(deskId))
        assertEquals(work.id, settings.state.value.manualModeId)
    }

    @Test
    fun `during a lock period a looser sticker does nothing`() = runTest {
        lockedUntil = later(7.days)
        assertEquals(TapOutcome.Refused("Loose", lockedUntil), tap.tap(bedId))
        assertNull(settings.state.value.manualModeId)
    }

    @Test
    fun `a QR key with the same hash doesn't make a sticker a key`() = runTest {
        keys.list.value = listOf(PhysicalKey(1, KeyType.QR, "Code", KeySecrets.hashOf(deskId)))
        tap.tap(deskId)
        assertTrue(tap.tap(deskId) is TapOutcome.AlreadyOn)
    }

    @Test
    fun `an unknown sticker does nothing`() = runTest {
        assertEquals(TapOutcome.Unknown, tap.tap(byteArrayOf(1, 2, 3)))
        assertTrue(events.events.value.isEmpty())
        assertNull(settings.state.value.manualModeId)
    }

    @Test
    fun `a sticker whose mode is gone says so`() = runTest {
        modes.list.value = listOf(loose)
        assertEquals(TapOutcome.ModeGone, tap.tap(deskId))
    }

    @Test
    fun `lengths end after some hours, at a time, or when the day resets`() {
        val zone = clock.zone
        val day = DayBoundary(clock)
        assertEquals(later(4.hours), ModeLength.ForHours(4).endAt(clock.now, zone, day))
        assertEquals(Instant.parse("2026-01-15T18:00:00Z"), ModeLength.UntilTime(LocalTime.of(18, 0)).endAt(clock.now, zone, day))
        assertEquals(Instant.parse("2026-01-16T09:00:00Z"), ModeLength.UntilTime(LocalTime.of(9, 0)).endAt(clock.now, zone, day))
        assertEquals(Instant.parse("2026-01-16T04:00:00Z"), ModeLength.UntilReset.endAt(clock.now, zone, day))
    }

    /** Applies hand picks to the settings, weighed over time as the app weighs them. */
    private inner class ModeTarget : SettingsTarget {
        override suspend fun direction(change: SettingChange): Direction? {
            val switch = change as? SetManualMode ?: return null
            val to = switch.modeId?.let { ManualPick(it, switch.untilEpochMillis?.let(Instant::ofEpochMilli)) }
            return ModeTimeline.switchDirection(clock.now, clock.zone, modes.list.value, base, settings.state.value.manualPickAt(clock.now), to)
        }

        override suspend fun apply(change: SettingChange) {
            val switch = change as? SetManualMode ?: return
            settings.update { it.copy(manualModeId = switch.modeId, manualModeUntil = switch.untilEpochMillis?.let(Instant::ofEpochMilli)) }
        }
    }

    private class FakeModes(initial: List<Mode>) : ModeRepository {
        val list = MutableStateFlow(initial)
        override val modes: Flow<List<Mode>> = list

        override suspend fun all(): List<Mode> = list.value

        override suspend fun get(id: Long): Mode? = list.value.firstOrNull { it.id == id }

        override suspend fun update(mode: Mode) = Unit

        override suspend fun add(mode: Mode): Long = 0

        override suspend fun delete(id: Long) = Unit
    }

    private class FakeKeys : KeyRepository {
        val list = MutableStateFlow<List<PhysicalKey>>(emptyList())
        override val keys: Flow<List<PhysicalKey>> = list

        override suspend fun all(): List<PhysicalKey> = list.value

        override suspend fun get(id: Long): PhysicalKey? = list.value.firstOrNull { it.id == id }

        override suspend fun add(type: KeyType, label: String, secretHash: String) = Unit

        override suspend fun delete(id: Long) = Unit
    }

    private class FakeStickers(initial: List<ModeSticker>) : ModeStickerRepository {
        val list = MutableStateFlow(initial)
        override val stickers: Flow<List<ModeSticker>> = list

        override suspend fun all(): List<ModeSticker> = list.value

        override suspend fun byHash(tagHash: String): ModeSticker? = list.value.firstOrNull { it.tagHash == tagHash }

        override suspend fun save(sticker: ModeSticker) {
            list.value = list.value.filterNot { it.tagHash == sticker.tagHash } + sticker
        }

        override suspend fun delete(id: Long) {
            list.value = list.value.filterNot { it.id == id }
        }

        override suspend fun deleteForMode(modeId: Long) {
            list.value = list.value.filterNot { it.modeId == modeId }
        }

        override suspend fun replaceAll(stickers: List<ModeSticker>) {
            list.value = stickers
        }
    }
}
