package app.minimise.places.domain

import app.minimise.core.Defaults
import app.minimise.core.prefs.SettingsStore
import app.minimise.core.prefs.current
import app.minimise.core.time.DayBoundary
import app.minimise.core.time.TimeSource
import app.minimise.usage.domain.Event
import app.minimise.usage.domain.EventLog
import app.minimise.usage.domain.EventType
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Where the phone's location comes from. Only ever asked while Enough is in front, so no background location. */
interface PlaceReadings {
    /** Precise location is allowed. Approximate alone is moved by up to about 2 km on purpose, too far to tell places apart. */
    fun precise(): Boolean

    /** Location is switched on in the phone's settings. */
    fun locationOn(): Boolean

    /**
     * A reading no older than [maxAge], taken now if need be; never an older one. Null when none came. Zero
     * always takes a new one, as adding a place does.
     */
    suspend fun fresh(maxAge: Duration = Defaults.PLACE_READING_FRESH_FOR): LocationReading?
}

/** How the last check went, so Places can say why it couldn't tell where the phone is. */
enum class PlaceCheck {
    /** Not checked yet, or there are no places to check. */
    NONE,

    /** A reading placed the phone. */
    OK,

    /** Only approximate location is allowed. */
    NEEDS_PRECISE,

    /** Location is off in the phone's settings. */
    LOCATION_OFF,

    /** No reading came in time. */
    NO_FIX,

    /** The reading came from a mock location app, so it was ignored. */
    MOCK,

    /** The reading was too rough to tell a place from the street outside. */
    INACCURATE,
}

/**
 * Decides which saved place the phone is at, from one reading taken when home is shown. The answer is kept
 * in settings with when it was confirmed, so rules read it without waiting for a reading.
 *
 * No reading isn't leaving: with location off, precise location taken away or no fix, the last place stays
 * until a reading shows otherwise or the usage day ends. Actually leaving is the only way to the away mode.
 */
@Singleton
class PlaceTracker @Inject constructor(
    private val places: PlaceRepository,
    private val readings: PlaceReadings,
    private val settingsStore: SettingsStore,
    private val timeSource: TimeSource,
    private val dayBoundary: DayBoundary,
    private val eventLog: EventLog,
) {
    private val running = Mutex()
    private val _lastCheck = MutableStateFlow(PlaceCheck.NONE)

    val lastCheck: StateFlow<PlaceCheck> = _lastCheck.asStateFlow()

    /** Takes a reading and places the phone. Does nothing without places, or while a check is already running. */
    suspend fun check() {
        if (!running.tryLock()) return
        try {
            _lastCheck.value = checkLocked()
        } finally {
            running.unlock()
        }
    }

    private suspend fun checkLocked(): PlaceCheck {
        val saved = places.all()
        if (saved.isEmpty()) return PlaceCheck.NONE
        if (!readings.precise()) return PlaceCheck.NEEDS_PRECISE
        if (!readings.locationOn()) return PlaceCheck.LOCATION_OFF
        val reading = readings.fresh() ?: return PlaceCheck.NO_FIX
        val now = timeSource.now()
        val before = PlaceModes.currentFix(settingsStore.current().placeFix, now, dayBoundary::dayOf)
        // TODO(question): wait for two readings inside a place before switching to it, so a bus passing the
        // gym doesn't turn on Gym mode?
        return when (val decision = PlaceRules.decide(reading, saved, before?.placeId)) {
            is PlaceDecision.Ignored -> when (decision.reason) {
                IgnoredReason.MOCK -> PlaceCheck.MOCK
                IgnoredReason.INACCURATE -> PlaceCheck.INACCURATE
            }
            is PlaceDecision.At -> {
                settingsStore.update { it.copy(placeFix = PlaceFix(decision.placeId, now)) }
                if (before == null || before.placeId != decision.placeId) logChange(decision.placeId)
                PlaceCheck.OK
            }
        }
    }

    /** The place's id, or "away". Never coordinates, so the CSV export holds none. */
    private suspend fun logChange(placeId: Long?) {
        eventLog.log(
            Event(
                type = EventType.PLACE_CHANGED,
                startAt = timeSource.now(),
                data = buildJsonObject { if (placeId != null) put("place", placeId) else put("place", AWAY) }.toString(),
            ),
        )
    }

    companion object {
        /** [EventType.PLACE_CHANGED]'s data when the phone is at none of its places. */
        const val AWAY = "away"
    }
}
