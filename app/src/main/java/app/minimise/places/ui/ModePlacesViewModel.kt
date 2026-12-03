package app.minimise.places.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.minimise.core.Defaults
import app.minimise.core.prefs.SettingsStore
import app.minimise.core.time.DayBoundary
import app.minimise.core.time.TimeSource
import app.minimise.core.time.durationBetween
import app.minimise.launcher.ui.Destination
import app.minimise.modes.domain.Mode
import app.minimise.modes.domain.ModeRepository
import app.minimise.places.domain.LocationReading
import app.minimise.places.domain.Place
import app.minimise.places.domain.PlaceCheck
import app.minimise.places.domain.PlaceReadings
import app.minimise.places.domain.PlaceRepository
import app.minimise.places.domain.PlaceRules
import app.minimise.places.domain.PlaceTracker
import app.minimise.settings.domain.GuardResult
import app.minimise.settings.domain.RemovePlace
import app.minimise.settings.domain.SavePlace
import app.minimise.settings.domain.SettingsGuard
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.math.ceil
import kotlin.time.Duration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** @property pendingIn how long until a waiting change to it applies; [removing] when that change removes it. */
data class PlaceRow(val place: Place, val pendingIn: Duration? = null, val removing: Boolean = false)

/** A place being added that waits, since it makes things looser. */
data class PendingPlace(val name: String, val applyIn: Duration)

/**
 * A place being added or edited. [latitude] and [longitude] null keep an edited place where it is.
 * [accuracyMeters] is how rough the reading it was placed by is, so smaller radii are offered no more.
 */
data class PlaceDraft(
    val id: Long,
    val name: String,
    val radiusMeters: Int,
    val modeId: Long,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val accuracyMeters: Int? = null,
) {
    val isNew: Boolean get() = id == 0L
}

/** Why "Add where I am now" got no reading it could use. */
enum class LocateProblem { LOCATION_OFF, NO_FIX, MOCK, TOO_ROUGH }

data class ModePlacesUiState(
    val places: List<PlaceRow> = emptyList(),
    val pendingAdds: List<PendingPlace> = emptyList(),
    val modes: List<Mode> = emptyList(),
    /** Precise location is allowed. Without it places stay off and the section says why. */
    val precise: Boolean = true,
    val locating: Boolean = false,
    val problem: LocateProblem? = null,
    /** How rough a reading too rough to use was, in metres. */
    val roughMeters: Int? = null,
    val draft: PlaceDraft? = null,
    /** The last save or removal waits 24 hours. */
    val savedLater: Boolean = false,
    val where: PlaceWhere = PlaceWhere.Unknown,
    val lastCheck: PlaceCheck = PlaceCheck.NONE,
    /** Any place at all, for any mode: only then is where the phone is worth showing. */
    val anyPlaces: Boolean = false,
)

/** A mode's places, in its editor: add one where the phone is now, and rename, resize, move or remove one. */
@HiltViewModel
class ModePlacesViewModel @Inject constructor(
    savedState: SavedStateHandle,
    placeRepository: PlaceRepository,
    modeRepository: ModeRepository,
    settingsStore: SettingsStore,
    tracker: PlaceTracker,
    private val readings: PlaceReadings,
    private val settingsGuard: SettingsGuard,
    private val timeSource: TimeSource,
    private val dayBoundary: DayBoundary,
) : ViewModel() {
    private val modeId = savedState.toRoute<Destination.ModeEdit>().id
    private val local = MutableStateFlow(Local(precise = readings.precise()))

    val uiState: StateFlow<ModePlacesUiState> = combine(
        placeRepository.places,
        modeRepository.modes,
        settingsGuard.pending,
        combine(settingsStore.settings, tracker.lastCheck, ::Pair),
        local,
    ) { places, modes, pending, (settings, lastCheck), local ->
        val now = timeSource.now()
        ModePlacesUiState(
            places = places.filter { it.modeId == modeId }.map { place ->
                val change = pending.firstOrNull { it.change.key == "place:${place.id}" }
                PlaceRow(place, change?.let { durationBetween(now, it.applyAt) }, removing = change?.change is RemovePlace)
            },
            pendingAdds = pending.mapNotNull { p ->
                (p.change as? SavePlace)?.takeIf { it.id == 0L && it.modeId == modeId }?.let { PendingPlace(it.name, durationBetween(now, p.applyAt)) }
            },
            modes = modes,
            precise = local.precise,
            locating = local.locating,
            problem = local.problem,
            roughMeters = local.roughMeters,
            draft = local.draft,
            savedLater = local.savedLater,
            where = PlaceWhere.of(settings, places, now, dayBoundary::dayOf),
            lastCheck = lastCheck,
            anyPlaces = places.isNotEmpty(),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ModePlacesUiState())

    /** Back from the permission dialog or App info: precise location may have changed. */
    fun onResume() = local.update { it.copy(precise = readings.precise()) }

    /** Takes one fresh reading, then asks for a name and a radius. The caller asks for precise location first. */
    fun onAddHere() = locate { reading, accuracy ->
        val radius = Defaults.PLACE_RADIUS_METERS.takeIf { it >= accuracy } ?: PlaceRules.RADII.first { it >= accuracy }
        local.update {
            it.copy(draft = PlaceDraft(0, "", radius, modeId, reading.latitude, reading.longitude, accuracy))
        }
    }

    fun onPlaceTapped(place: Place) = local.update {
        it.copy(draft = PlaceDraft(place.id, place.name, place.radiusMeters, place.modeId), problem = null, savedLater = false)
    }

    /** Moves the place being edited to where the phone is now. */
    fun onMoveHere() = locate { reading, accuracy ->
        local.update { state ->
            val draft = state.draft ?: return@update state
            state.copy(
                draft = draft.copy(
                    latitude = reading.latitude,
                    longitude = reading.longitude,
                    accuracyMeters = accuracy,
                    radiusMeters = draft.radiusMeters.takeIf { it >= accuracy } ?: PlaceRules.RADII.first { it >= accuracy },
                ),
            )
        }
    }

    fun onNameChange(name: String) = updateDraft { it.copy(name = name.take(Place.MAX_NAME_LENGTH)) }

    fun onRadiusChange(meters: Int) = updateDraft { it.copy(radiusMeters = meters) }

    fun onModeChange(id: Long) = updateDraft { it.copy(modeId = id) }

    fun onDraftDismissed() = local.update { it.copy(draft = null, problem = null) }

    fun onSave() {
        val draft = local.value.draft ?: return
        val name = draft.name.trim()
        if (name.isEmpty()) return
        local.update { it.copy(draft = null) }
        viewModelScope.launch {
            val result = settingsGuard.request(
                SavePlace(
                    id = draft.id,
                    name = name,
                    modeId = draft.modeId,
                    radiusMeters = draft.radiusMeters,
                    latitude = draft.latitude,
                    longitude = draft.longitude,
                ),
            )
            local.update { it.copy(savedLater = result is GuardResult.Scheduled) }
        }
    }

    fun onRemove() {
        val draft = local.value.draft?.takeIf { !it.isNew } ?: return
        local.update { it.copy(draft = null) }
        viewModelScope.launch {
            val result = settingsGuard.request(RemovePlace(draft.id))
            local.update { it.copy(savedLater = result is GuardResult.Scheduled) }
        }
    }

    private fun updateDraft(change: (PlaceDraft) -> PlaceDraft) = local.update { state -> state.copy(draft = state.draft?.let(change)) }

    /** One reading, never an older one. Mock readings and ones too rough for the largest radius aren't used. */
    private fun locate(onReading: (LocationReading, Int) -> Unit) {
        if (local.value.locating) return
        local.update { it.copy(locating = true, problem = null, savedLater = false) }
        viewModelScope.launch {
            val precise = readings.precise()
            var problem: LocateProblem? = null
            var rough: Int? = null
            if (!precise) {
                // The section asks again; nothing to read until then.
            } else if (!readings.locationOn()) {
                problem = LocateProblem.LOCATION_OFF
            } else {
                // Always a new reading: the place goes where the phone is now, not where it was a minute ago.
                val reading = readings.fresh(maxAge = Duration.ZERO)
                val accuracy = reading?.accuracyMeters?.let { ceil(it.toDouble()).toInt() }
                when {
                    reading == null -> problem = LocateProblem.NO_FIX
                    reading.isMock -> problem = LocateProblem.MOCK
                    accuracy == null || accuracy > PlaceRules.RADII.last() -> {
                        problem = LocateProblem.TOO_ROUGH
                        rough = accuracy
                    }
                    else -> onReading(reading, accuracy)
                }
            }
            local.update { it.copy(locating = false, precise = precise, problem = problem, roughMeters = rough) }
        }
    }

    private data class Local(
        val precise: Boolean,
        val locating: Boolean = false,
        val problem: LocateProblem? = null,
        val roughMeters: Int? = null,
        val draft: PlaceDraft? = null,
        val savedLater: Boolean = false,
    )
}
