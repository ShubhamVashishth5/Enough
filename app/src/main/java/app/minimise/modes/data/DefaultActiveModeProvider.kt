package app.minimise.modes.data

import app.minimise.core.prefs.SettingsStore
import app.minimise.core.prefs.current
import app.minimise.core.time.DayBoundary
import app.minimise.core.time.TimeSource
import app.minimise.modes.domain.ActiveModeProvider
import app.minimise.modes.domain.Mode
import app.minimise.modes.domain.ModeRepository
import app.minimise.modes.domain.ModeTimeline
import app.minimise.modes.domain.ModeValues
import app.minimise.modes.domain.manualPickAt
import app.minimise.places.domain.PlaceModes
import app.minimise.places.domain.PlaceRepository
import javax.inject.Inject

class DefaultActiveModeProvider @Inject constructor(
    private val modes: ModeRepository,
    private val places: PlaceRepository,
    private val settingsStore: SettingsStore,
    private val timeSource: TimeSource,
    private val dayBoundary: DayBoundary,
) : ActiveModeProvider {
    override suspend fun active(): Mode? {
        val now = timeSource.now()
        return ModeTimeline.activeAt(now, timeSource.zone(), modes.all(), settingsStore.current().manualPickAt(now), placeModeId())
    }

    override suspend fun placeModeId(): Long? {
        val settings = settingsStore.current()
        val fix = PlaceModes.currentFix(settings.placeFix, timeSource.now(), dayBoundary::dayOf)
        return PlaceModes.modeIdFor(fix, places.all(), settings.awayModeId)
    }

    override suspend fun values(): ModeValues = active()?.values ?: baseValues()

    override suspend fun baseValues(): ModeValues =
        settingsStore.current().let { ModeValues(budget = it.dailyBudget, waitSteps = it.waitSteps, allowlist = null) }
}
