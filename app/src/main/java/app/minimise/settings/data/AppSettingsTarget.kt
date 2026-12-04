package app.minimise.settings.data

import app.minimise.apps.domain.AppRepository
import app.minimise.core.Defaults
import app.minimise.core.prefs.SettingsStore
import app.minimise.core.prefs.current
import app.minimise.core.time.TimeSource
import app.minimise.core.time.WeeklyWindow
import app.minimise.keys.domain.KeyRepository
import app.minimise.keys.domain.KeyType
import app.minimise.modes.domain.ActiveModeProvider
import app.minimise.modes.domain.ManualPick
import app.minimise.modes.domain.Mode
import app.minimise.modes.domain.ModeRepository
import app.minimise.modes.domain.ModeTimeline
import app.minimise.modes.domain.ModeValues
import app.minimise.modes.domain.manualPickAt
import app.minimise.modes.domain.modeEditDirection
import app.minimise.places.domain.Place
import app.minimise.places.domain.PlaceModes
import app.minimise.places.domain.PlaceRepository
import app.minimise.stickers.domain.ModeStickerRepository
import app.minimise.settings.domain.RemovePlace
import app.minimise.settings.domain.SavePlace
import app.minimise.settings.domain.SetAwayMode
import app.minimise.settings.domain.RemoveMode
import app.minimise.settings.domain.SetBreatheWait
import app.minimise.settings.domain.breatheWaitChangeDirection
import app.minimise.schedules.domain.Schedule
import app.minimise.schedules.domain.ScheduleRepository
import app.minimise.settings.domain.AddKey
import app.minimise.settings.domain.RemoveFriendKey
import app.minimise.settings.domain.SetFriendKey
import app.minimise.settings.domain.addKeyDirection
import app.minimise.settings.domain.removeFriendKeyDirection
import app.minimise.settings.domain.setFriendKeyDirection
import app.minimise.unlock.domain.FriendAuthenticatorRepository
import app.minimise.unlock.domain.FriendCodeRepository
import app.minimise.settings.domain.Direction
import app.minimise.settings.domain.RemoveKey
import app.minimise.settings.domain.RemoveSchedule
import app.minimise.settings.domain.SaveMode
import app.minimise.settings.domain.SaveSchedule
import app.minimise.settings.domain.SetAppKind
import app.minimise.settings.domain.SetBudget
import app.minimise.settings.domain.SetDayStart
import app.minimise.settings.domain.SetWaitSteps
import app.minimise.settings.domain.SetVaultWait
import app.minimise.settings.domain.vaultWaitChangeDirection
import app.minimise.modes.domain.waitStepsChangeDirection
import app.minimise.settings.domain.dayStartChangeDirection
import app.minimise.settings.domain.SetFeedBlocked
import app.minimise.settings.domain.StartLock
import app.minimise.settings.domain.SetTaper
import app.minimise.settings.domain.SetEarnIt
import app.minimise.settings.domain.SetCalendarFocus
import app.minimise.core.time.DayBoundary
import app.minimise.settings.domain.SetFirstHourRule
import app.minimise.settings.domain.SetManualMode
import app.minimise.settings.domain.SetOpenLimit
import app.minimise.settings.domain.SettingChange
import app.minimise.settings.domain.SettingsTarget
import app.minimise.settings.domain.budgetChangeDirection
import app.minimise.settings.domain.kindChangeDirection
import app.minimise.settings.domain.openLimitChangeDirection
import app.minimise.settings.domain.scheduleChangeDirection
import app.minimise.settings.domain.switchDirection
import java.time.Instant
import javax.inject.Inject
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class AppSettingsTarget @Inject constructor(
    private val appRepository: AppRepository,
    private val settingsStore: SettingsStore,
    private val scheduleRepository: ScheduleRepository,
    private val keyRepository: KeyRepository,
    private val modeRepository: ModeRepository,
    private val placeRepository: PlaceRepository,
    private val stickerRepository: ModeStickerRepository,
    private val authenticators: FriendAuthenticatorRepository,
    private val friendCodes: FriendCodeRepository,
    private val activeMode: ActiveModeProvider,
    private val dayBoundary: DayBoundary,
    private val timeSource: TimeSource,
) : SettingsTarget {
    override suspend fun direction(change: SettingChange): Direction? = when (change) {
        is SetAppKind -> kindChangeDirection(from = appRepository.kindOf(change.packageName), to = change.kind)
        is SetBudget -> budgetChangeDirection(
            fromMinutes = settingsStore.current().dailyBudget.inWholeMinutes.toInt(),
            toMinutes = change.minutes,
        )
        is SetDayStart -> dayStartChangeDirection(from = settingsStore.current().dayStart, to = change.time)
        // Steps that aren't all positive (only a damaged backup could hold them) change nothing.
        is SetWaitSteps -> change.steps()?.let { waitStepsChangeDirection(from = settingsStore.current().waitSteps, to = it) }
        is SetOpenLimit -> openLimitChangeDirection(from = appRepository.openLimitOf(change.packageName), to = change.limit)
        is SetVaultWait -> vaultWaitChangeDirection(from = appRepository.vaultWaitOf(change.packageName), to = change.seconds?.takeIf { it > 0 })
        is SetBreatheWait -> breatheWaitChangeDirection(
            from = appRepository.breatheWaitOf(change.packageName),
            to = change.seconds,
            usualSeconds = settingsStore.current().waitSteps.first().inWholeSeconds.toInt(),
        )
        is SaveSchedule -> {
            val old = scheduleRepository.get(change.id)
            scheduleChangeDirection(old?.window, old?.name, change.window(), change.name)
        }
        is RemoveSchedule -> if (scheduleRepository.get(change.id) != null) Direction.LOOSEN else null
        is SetFirstHourRule -> switchDirection(from = settingsStore.current().firstHourRule, to = change.enabled)
        is SetFeedBlocked -> switchDirection(from = change.feedId in settingsStore.current().blockedFeeds, to = change.blocked)
        // A floor behaves like a limit: adding or lowering one tightens, raising or removing one loosens.
        is SetTaper -> openLimitChangeDirection(from = settingsStore.current().taperFloorMinutes, to = change.floorMinutes)
        is SetEarnIt -> switchDirection(from = !settingsStore.current().earnIt, to = !change.enabled)
        is SetCalendarFocus -> switchDirection(from = settingsStore.current().calendarFocus, to = change.enabled)
        // Only ever lengthens a lock; anything else is no change at all.
        is StartLock -> {
            val current = settingsStore.current().lockedUntil?.toEpochMilli() ?: Long.MIN_VALUE
            if (change.untilEpochMillis > current) Direction.TIGHTEN else null
        }
        is AddKey -> addKeyDirection(alreadyPaired = keyRepository.all().any { it.secretHash == change.secretHash })
        is RemoveKey -> if (keyRepository.get(change.id) != null) Direction.LOOSEN else null
        is SetFriendKey -> setFriendKeyDirection(waiting = authenticators.get(change.authenticatorId)?.active == false)
        is RemoveFriendKey -> removeFriendKeyDirection(exists = authenticators.active() != null || friendCodes.unusedCount() > 0)
        // Weighed over time, until both the old pick and the new one have handed back to the schedules.
        // The same values throughout (say, picking the mode whose schedule is on now) just records it.
        is SetManualMode -> {
            val now = timeSource.now()
            val to = change.modeId?.let { ManualPick(it, change.untilEpochMillis?.let(Instant::ofEpochMilli)) }
            switchDirection(now, from = settingsStore.current().manualPickAt(now), to = to)
        }
        is SaveMode -> if (change.id == NEW_MODE) {
            // A new mode does nothing until it's picked or its hours come, so only its schedule counts.
            val mode = change.newMode()
            modeEditDirection(activeMode.baseValues(), mode.copy(schedule = null), mode.values, mode.schedule) ?: Direction.TIGHTEN
        } else {
            modeRepository.get(change.id)?.let { old ->
                val edited = change.applyTo(old)
                // A new name alone changes no rule.
                modeEditDirection(activeMode.baseValues(), old, edited.values, edited.schedule)
                    ?: Direction.TIGHTEN.takeIf { edited.name != old.name }
            }
        }
        // A mode with places, or the away mode, stays until its places are gone and away points elsewhere.
        is RemoveMode -> modeRepository.get(change.id)?.takeIf { it.isCustom && !hasPlaces(it.id) }?.let { mode ->
            // Its hours go, and if it's the hand-picked mode the pick ends now.
            val hours = modeEditDirection(activeMode.baseValues(), mode, mode.values, newSchedule = null)
            val now = timeSource.now()
            val pick = settingsStore.current().manualPickAt(now)
            val pickEnds = if (pick?.modeId == mode.id) switchDirection(now, from = pick, to = null) else null
            if (hours == Direction.LOOSEN || pickEnds == Direction.LOOSEN) Direction.LOOSEN else Direction.TIGHTEN
        }
        is SavePlace -> savePlaceDirection(change)
        is RemovePlace -> placeRepository.get(change.id)?.let { place ->
            PlaceModes.removeDirection(
                base = activeMode.baseValues(),
                away = valuesOf(settingsStore.current().awayModeId),
                place = valuesOf(place.modeId),
                lastPlace = placeRepository.all().size == 1,
            )
        }
        is SetAwayMode -> {
            val old = settingsStore.current().awayModeId
            // A mode that's gone since the change was asked for changes nothing.
            if (change.modeId != null && modeRepository.get(change.modeId) == null) {
                null
            } else {
                PlaceModes.awayDirection(old, change.modeId, valuesOf(old), valuesOf(change.modeId))
            }
        }
    }

    /** A new place weighed against the away mode it takes over from; an edit against the place as it is. */
    private suspend fun savePlaceDirection(change: SavePlace): Direction? {
        val mode = modeRepository.get(change.modeId) ?: return null
        if (change.radiusMeters <= 0) return null
        if (change.id == NEW_PLACE) {
            if (change.latitude == null || change.longitude == null || change.name.isBlank()) return null
            return PlaceModes.addDirection(
                base = activeMode.baseValues(),
                away = valuesOf(settingsStore.current().awayModeId),
                place = mode.values,
                firstPlace = placeRepository.all().isEmpty(),
            )
        }
        val old = placeRepository.get(change.id) ?: return null
        return PlaceModes.editDirection(old, change.applyTo(old), valuesOf(old.modeId), mode.values)
    }

    /** A mode's values, or the main settings' for none (or one that's gone). */
    private suspend fun valuesOf(modeId: Long?): ModeValues =
        modeId?.let { modeRepository.get(it)?.values } ?: activeMode.baseValues()

    private suspend fun hasPlaces(modeId: Long): Boolean =
        settingsStore.current().awayModeId == modeId || placeRepository.all().any { it.modeId == modeId }

    override suspend fun apply(change: SettingChange) = when (change) {
        is SetAppKind -> appRepository.setKind(change.packageName, change.kind)
        is SetBudget -> settingsStore.update { it.copy(dailyBudget = change.minutes.minutes) }
        is SetDayStart -> settingsStore.update { it.copy(dayStart = change.time) }
        is SetWaitSteps -> change.steps()?.let { steps -> settingsStore.update { it.copy(waitSteps = steps) } } ?: Unit
        is SetOpenLimit -> appRepository.setOpenLimit(change.packageName, change.limit)
        is SetBreatheWait -> appRepository.setBreatheWait(change.packageName, change.seconds)
        is SetVaultWait -> appRepository.setVaultWait(change.packageName, change.seconds?.takeIf { it > 0 })
        is SaveSchedule -> scheduleRepository.save(Schedule(change.id, change.name, change.window()))
        is RemoveSchedule -> scheduleRepository.delete(change.id)
        is SetFirstHourRule -> settingsStore.update { it.copy(firstHourRule = change.enabled) }
        is StartLock -> settingsStore.update { it.copy(lockedUntil = Instant.ofEpochMilli(change.untilEpochMillis)) }
        is SetTaper -> {
            // Switching taper on starts counting from this week, so the first cut is next week.
            val week = dayBoundary.weekStartOf(dayBoundary.today())
            settingsStore.update {
                it.copy(taperFloorMinutes = change.floorMinutes, taperWeek = if (it.taperFloorMinutes == null) week else it.taperWeek)
            }
        }
        is SetEarnIt -> settingsStore.update { it.copy(earnIt = change.enabled) }
        is SetCalendarFocus -> settingsStore.update { it.copy(calendarFocus = change.enabled) }
        is SetFeedBlocked -> settingsStore.update {
            it.copy(blockedFeeds = if (change.blocked) it.blockedFeeds + change.feedId else it.blockedFeeds - change.feedId)
        }
        is AddKey -> keyRepository.add(KeyType.valueOf(change.type), change.label, change.secretHash)
        is RemoveKey -> keyRepository.delete(change.id)
        // The one-time codes from before stop working once an authenticator takes over.
        is SetFriendKey -> {
            authenticators.activate(change.authenticatorId)
            friendCodes.replaceAll(emptyList())
        }
        is RemoveFriendKey -> {
            authenticators.deleteAll()
            friendCodes.replaceAll(emptyList())
        }
        is SetManualMode -> {
            // A switch that waited may name a mode removed since: then it's back to the schedules.
            val pick = change.modeId?.takeIf { modeRepository.get(it) != null }
            settingsStore.update {
                it.copy(manualModeId = pick, manualModeUntil = change.untilEpochMillis?.takeIf { pick != null }?.let(Instant::ofEpochMilli))
            }
        }
        is SaveMode -> if (change.id == NEW_MODE) {
            modeRepository.add(change.newMode())
            Unit
        } else {
            modeRepository.get(change.id)?.let { modeRepository.update(change.applyTo(it)) } ?: Unit
        }
        is RemoveMode -> if (hasPlaces(change.id)) {
            Unit
        } else {
            modeRepository.delete(change.id)
            stickerRepository.deleteForMode(change.id)
            settingsStore.update { if (it.manualModeId == change.id) it.copy(manualModeId = null, manualModeUntil = null) else it }
        }
        is SavePlace -> applyPlace(change)
        is RemovePlace -> {
            placeRepository.delete(change.id)
            // The phone was at it as of the last reading, so it's now at none of the places left.
            settingsStore.update { settings ->
                settings.placeFix?.takeIf { it.placeId == change.id }?.let { settings.copy(placeFix = it.copy(placeId = null)) } ?: settings
            }
        }
        is SetAwayMode -> {
            val mode = change.modeId?.takeIf { modeRepository.get(it) != null }
            settingsStore.update { it.copy(awayModeId = mode) }
        }
    }

    private suspend fun applyPlace(change: SavePlace) {
        // A change that waited may name a mode removed since: then it does nothing.
        if (modeRepository.get(change.modeId) == null) return
        if (change.id == NEW_PLACE) {
            val latitude = change.latitude ?: return
            val longitude = change.longitude ?: return
            placeRepository.save(
                Place(
                    id = NEW_PLACE,
                    name = change.name.trim().take(Place.MAX_NAME_LENGTH),
                    latitude = latitude,
                    longitude = longitude,
                    radiusMeters = change.radiusMeters,
                    modeId = change.modeId,
                ),
            )
        } else {
            placeRepository.get(change.id)?.let { placeRepository.save(change.applyTo(it)) }
        }
    }

    private fun SavePlace.applyTo(place: Place) = place.copy(
        name = name.trim().take(Place.MAX_NAME_LENGTH).ifEmpty { place.name },
        latitude = latitude ?: place.latitude,
        longitude = longitude ?: place.longitude,
        radiusMeters = radiusMeters,
        modeId = modeId,
    )

    private suspend fun switchDirection(now: Instant, from: ManualPick?, to: ManualPick?): Direction? =
        ModeTimeline.switchDirection(now, timeSource.zone(), modeRepository.all(), activeMode.baseValues(), from, to, activeMode.placeModeId())

    private fun SaveMode.applyTo(mode: Mode) = mode.copy(
        // Only the user's own modes are renamed; the shipped ones keep their names.
        name = name?.trim()?.takeIf { it.isNotEmpty() && mode.isCustom } ?: mode.name,
        values = mode.values.copy(
            budget = budgetMinutes.minutes,
            waitSteps = waitStepsSeconds?.takeIf { it.isNotEmpty() }?.map { it.seconds } ?: mode.values.waitSteps,
            allowlist = allowlist?.toSet(),
        ),
        schedule = schedule(),
    )

    private fun SaveMode.newMode() = Mode(
        id = NEW_MODE,
        name = name?.trim().orEmpty(),
        values = ModeValues(
            budget = budgetMinutes.minutes,
            waitSteps = waitStepsSeconds?.takeIf { it.isNotEmpty() }?.map { it.seconds } ?: Defaults.WAIT_STEPS,
            allowlist = allowlist?.toSet(),
        ),
        schedule = schedule(),
    )

    private fun SaveMode.schedule() =
        if (scheduleDays == 0) null else WeeklyWindow.fromStored(scheduleDays, scheduleStartMinute, scheduleEndMinute)

    private fun SaveSchedule.window() = WeeklyWindow.fromStored(days, startMinute, endMinute)

    private fun SetWaitSteps.steps() = seconds.takeIf { it.isNotEmpty() && it.all { s -> s > 0 } }?.map { it.seconds }

    private companion object {
        /** [SaveMode] with this id adds a mode. */
        const val NEW_MODE = 0L

        /** [SavePlace] with this id adds a place. */
        const val NEW_PLACE = 0L
    }
}
