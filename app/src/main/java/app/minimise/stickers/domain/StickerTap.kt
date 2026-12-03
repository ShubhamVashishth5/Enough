package app.minimise.stickers.domain

import app.minimise.core.prefs.SettingsStore
import app.minimise.core.prefs.current
import app.minimise.core.time.DayBoundary
import app.minimise.core.time.TimeSource
import app.minimise.keys.domain.KeyRepository
import app.minimise.keys.domain.KeySecrets
import app.minimise.keys.domain.KeyType
import app.minimise.modes.domain.ModeRepository
import app.minimise.modes.domain.manualPickAt
import app.minimise.settings.domain.GuardResult
import app.minimise.settings.domain.SetManualMode
import app.minimise.settings.domain.SettingsGuard
import app.minimise.unlock.domain.UnlockMethodId
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.flow.first

/** What tapping a mode sticker did, for the one line that confirms it. */
sealed interface TapOutcome {
    /** Not a paired sticker (or the record copied onto another one): nothing happens. */
    data object Unknown : TapOutcome

    /** The sticker's mode has been removed since it was paired. */
    data object ModeGone : TapOutcome

    /** Stricter or the same: on now, until [until]. */
    data class Started(val mode: String, val until: Instant) : TapOutcome

    /** Looser, so it starts at [applyAt], like any looser pick. */
    data class Waiting(val mode: String, val applyAt: Instant) : TapOutcome

    /** Looser, during a lock period: nothing changes. */
    data class Refused(val mode: String, val lockedUntil: Instant?) : TapOutcome

    /** Already on by hand: how long it has left ([until] null: until changed). */
    data class AlreadyOn(val mode: String, val until: Instant?) : TapOutcome

    /** Already on, and the sticker is also the physical key: it ended at once. */
    data class Ended(val mode: String) : TapOutcome

    /** Already on, and the sticker is also the physical key, but a lock period is on: it keeps going. */
    data class CantEnd(val mode: String, val lockedUntil: Instant?) : TapOutcome
}

/**
 * A tapped mode sticker makes the same hand pick as the Modes screen, through [SettingsGuard]. Tapping the
 * sticker of the mode that's on shows how long it has left, and ends it early only when the sticker is also
 * the physical key: the key can already skip the 24-hour wait, so this is that skip in one tap.
 */
class StickerTap @Inject constructor(
    private val stickers: ModeStickerRepository,
    private val modes: ModeRepository,
    private val keys: KeyRepository,
    private val settingsStore: SettingsStore,
    private val settingsGuard: SettingsGuard,
    private val timeSource: TimeSource,
    private val dayBoundary: DayBoundary,
) {
    suspend fun tap(tagId: ByteArray): TapOutcome {
        val hash = KeySecrets.hashOf(tagId)
        val sticker = stickers.byHash(hash) ?: return TapOutcome.Unknown
        val mode = modes.get(sticker.modeId) ?: return TapOutcome.ModeGone
        settingsGuard.applyDue()
        val now = timeSource.now()
        val pick = settingsStore.current().manualPickAt(now)
        if (pick?.modeId == mode.id) {
            val isKey = keys.all().any { it.type == KeyType.NFC && it.secretHash == hash }
            return if (isKey) end(mode.name) else TapOutcome.AlreadyOn(mode.name, pick.until)
        }
        // A switch to this mode already waiting: say how long, rather than start its wait again.
        settingsGuard.pending.first()
            .firstOrNull { (it.change as? SetManualMode)?.modeId == mode.id }
            ?.let { return TapOutcome.Waiting(mode.name, it.applyAt) }
        val until = sticker.length.endAt(now, timeSource.zone(), dayBoundary)
        return when (val result = settingsGuard.request(SetManualMode(mode.id, until.toEpochMilli()), source = SOURCE)) {
            GuardResult.AppliedNow -> TapOutcome.Started(mode.name, until)
            is GuardResult.Scheduled -> TapOutcome.Waiting(mode.name, result.applyAt)
            is GuardResult.Refused -> TapOutcome.Refused(mode.name, result.until)
        }
    }

    /** Back to following the schedules now, skipping the wait as the physical key does. Not during a lock. */
    private suspend fun end(mode: String): TapOutcome {
        val follow = SetManualMode(null)
        return when (val result = settingsGuard.request(follow, source = SOURCE)) {
            GuardResult.AppliedNow -> TapOutcome.Ended(mode)
            is GuardResult.Refused -> TapOutcome.CantEnd(mode, result.until)
            is GuardResult.Scheduled -> {
                val waiting = settingsGuard.pending.first().firstOrNull { it.change == follow } ?: return TapOutcome.Ended(mode)
                when (val applied = settingsGuard.applyNow(waiting.id, UnlockMethodId.NFC_KEY, source = SOURCE)) {
                    is GuardResult.Refused -> TapOutcome.CantEnd(mode, applied.until)
                    else -> TapOutcome.Ended(mode)
                }
            }
        }
    }

    companion object {
        /** The SETTING_CHANGED event's "source" for a change made by tapping a sticker. */
        const val SOURCE = "sticker"
    }
}
