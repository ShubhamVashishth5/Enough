package app.minimise.places.domain

import app.minimise.core.prefs.Settings
import app.minimise.core.time.DayBoundary
import app.minimise.core.time.FakeTimeSource
import app.minimise.testing.FakeEventLog
import app.minimise.testing.FakeSettingsStore
import app.minimise.usage.domain.EventType
import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceTrackerTest {
    private val home = Place(1, "Home", 51.5000, -0.1200, 200, modeId = 3)
    private val work = Place(2, "Work", 51.5100, -0.1200, 200, modeId = 1)
    private val between = LocationReading(51.5050, -0.1200, 10f, isMock = false)

    private val clock = FakeTimeSource(now = Instant.parse("2026-01-15T08:00:00Z"))
    private val settings = FakeSettingsStore(Settings(awayModeId = 5))
    private val events = FakeEventLog()
    private val places = FakePlaces(listOf(home, work))
    private val readings = FakeReadings()
    private val tracker = PlaceTracker(places, readings, settings, clock, DayBoundary(clock), events)

    private fun at(place: Place, mock: Boolean = false) = LocationReading(place.latitude, place.longitude, 10f, mock)

    private val placeEvents get() = events.events.value.filter { it.type == EventType.PLACE_CHANGED }.map { it.data }

    @Test
    fun `home, then between, then work`() = runTest {
        readings.next = at(home)
        tracker.check()
        assertEquals(PlaceFix(home.id, clock.now), settings.state.value.placeFix)
        assertEquals(PlaceCheck.OK, tracker.lastCheck.value)

        clock.advance(20.minutes)
        readings.next = between
        tracker.check()
        assertEquals(PlaceFix(null, clock.now), settings.state.value.placeFix)

        clock.advance(20.minutes)
        readings.next = at(work)
        tracker.check()
        assertEquals(PlaceFix(work.id, clock.now), settings.state.value.placeFix)

        assertEquals(listOf("""{"place":1}""", """{"place":"away"}""", """{"place":2}"""), placeEvents)
    }

    @Test
    fun `staying put confirms the place without logging a change`() = runTest {
        readings.next = at(home)
        tracker.check()
        clock.advance(1.hours)
        tracker.check()
        assertEquals(PlaceFix(home.id, clock.now), settings.state.value.placeFix)
        assertEquals(1, placeEvents.size)
    }

    @Test
    fun `no reading isn't leaving`() = runTest {
        readings.next = at(home)
        tracker.check()
        val fix = settings.state.value.placeFix

        clock.advance(1.hours)
        readings.locationOn = false
        tracker.check()
        assertEquals(PlaceCheck.LOCATION_OFF, tracker.lastCheck.value)

        readings.locationOn = true
        readings.next = null
        tracker.check()
        assertEquals(PlaceCheck.NO_FIX, tracker.lastCheck.value)

        readings.precise = false
        tracker.check()
        assertEquals(PlaceCheck.NEEDS_PRECISE, tracker.lastCheck.value)

        assertEquals(fix, settings.state.value.placeFix)
        assertEquals(1, placeEvents.size)
    }

    @Test
    fun `a mock reading changes nothing`() = runTest {
        readings.next = at(home)
        tracker.check()
        readings.next = at(work, mock = true)
        tracker.check()
        assertEquals(PlaceCheck.MOCK, tracker.lastCheck.value)
        assertEquals(home.id, settings.state.value.placeFix?.placeId)
    }

    @Test
    fun `without places nothing is read`() = runTest {
        places.list.value = emptyList()
        readings.next = at(home)
        tracker.check()
        assertEquals(PlaceCheck.NONE, tracker.lastCheck.value)
        assertFalse(readings.asked)
        assertNull(settings.state.value.placeFix)
    }

    @Test
    fun `a new day starts with no place known, so arriving logs again`() = runTest {
        readings.next = at(home)
        tracker.check()
        clock.advance(24.hours)
        tracker.check()
        assertEquals(2, placeEvents.size)
        assertTrue(placeEvents.all { it == """{"place":1}""" })
    }

    private class FakePlaces(initial: List<Place>) : PlaceRepository {
        val list = MutableStateFlow(initial)
        override val places: Flow<List<Place>> = list

        override suspend fun all(): List<Place> = list.value

        override suspend fun get(id: Long): Place? = list.value.firstOrNull { it.id == id }

        override suspend fun save(place: Place) {
            list.value = list.value.filterNot { it.id == place.id } + place
        }

        override suspend fun delete(id: Long) {
            list.value = list.value.filterNot { it.id == id }
        }
    }

    private class FakeReadings : PlaceReadings {
        var precise = true
        var locationOn = true
        var next: LocationReading? = null
        var asked = false

        override fun precise(): Boolean = precise

        override fun locationOn(): Boolean = locationOn

        override suspend fun fresh(maxAge: Duration): LocationReading? {
            asked = true
            return next
        }
    }
}
