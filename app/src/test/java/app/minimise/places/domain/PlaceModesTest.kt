package app.minimise.places.domain

import app.minimise.core.Defaults
import app.minimise.modes.domain.ModeValues
import app.minimise.settings.domain.Direction
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaceModesTest {
    private val base = ModeValues(45.minutes, Defaults.WAIT_STEPS, allowlist = null)
    private val work = ModeValues(20.minutes, listOf(20, 40, 60, 120, 180).map { it.seconds }, allowlist = null)
    private val loose = ModeValues(90.minutes, Defaults.WAIT_STEPS, allowlist = null)

    private val home = Place(1, "Home", 51.5, -0.12, 200, modeId = 3)
    private val office = Place(2, "Office", 51.51, -0.12, 200, modeId = 1)

    /** Usage days start at 04:00 UTC. */
    private val dayOf: (Instant) -> LocalDate = { it.atOffset(ZoneOffset.UTC).minusHours(4).toLocalDate() }

    @Test
    fun `a fix counts until the usage day it was confirmed in ends`() {
        val fix = PlaceFix(home.id, Instant.parse("2026-01-15T23:00:00Z"))
        assertEquals(fix, PlaceModes.currentFix(fix, Instant.parse("2026-01-16T03:59:00Z"), dayOf))
        assertNull(PlaceModes.currentFix(fix, Instant.parse("2026-01-16T04:00:00Z"), dayOf))
        assertNull(PlaceModes.currentFix(null, Instant.parse("2026-01-16T03:00:00Z"), dayOf))
    }

    @Test
    fun `the fix's place picks the mode, and none of them picks the away mode`() {
        val at = Instant.parse("2026-01-15T12:00:00Z")
        val places = listOf(home, office)
        assertEquals(3L, PlaceModes.modeIdFor(PlaceFix(home.id, at), places, awayModeId = 7))
        assertEquals(7L, PlaceModes.modeIdFor(PlaceFix(null, at), places, awayModeId = 7))
        assertNull(PlaceModes.modeIdFor(PlaceFix(null, at), places, awayModeId = null))
        // A place that's gone is at none of the places left.
        assertEquals(7L, PlaceModes.modeIdFor(PlaceFix(99, at), places, awayModeId = 7))
        // No place known, or no places at all: nothing from places.
        assertNull(PlaceModes.modeIdFor(null, places, awayModeId = 7))
        assertNull(PlaceModes.modeIdFor(PlaceFix(null, at), emptyList(), awayModeId = 7))
    }

    @Test
    fun `adding a place weighs its mode against the away mode`() {
        assertEquals(Direction.TIGHTEN, PlaceModes.addDirection(base, away = base, place = work, firstPlace = false))
        assertEquals(Direction.TIGHTEN, PlaceModes.addDirection(base, away = base, place = base, firstPlace = false))
        assertEquals(Direction.LOOSEN, PlaceModes.addDirection(base, away = base, place = loose, firstPlace = false))
        assertEquals(Direction.LOOSEN, PlaceModes.addDirection(base, away = work, place = base, firstPlace = false))
    }

    @Test
    fun `the first place also brings in the away mode everywhere else`() {
        assertEquals(Direction.TIGHTEN, PlaceModes.addDirection(base, away = work, place = work, firstPlace = true))
        assertEquals(Direction.LOOSEN, PlaceModes.addDirection(base, away = loose, place = work, firstPlace = true))
        assertEquals(Direction.LOOSEN, PlaceModes.addDirection(base, away = work, place = loose, firstPlace = true))
    }

    @Test
    fun `moving a place or changing its radius always waits`() {
        assertEquals(Direction.LOOSEN, PlaceModes.editDirection(home, home.copy(latitude = 51.6), base, base))
        assertEquals(Direction.LOOSEN, PlaceModes.editDirection(home, home.copy(radiusMeters = 100), base, base))
        assertEquals(Direction.LOOSEN, PlaceModes.editDirection(home, home.copy(radiusMeters = 500, modeId = 1), base, work))
    }

    @Test
    fun `a place's new mode is weighed against the old one, and a new name alone changes no rule`() {
        assertEquals(Direction.TIGHTEN, PlaceModes.editDirection(home, home.copy(modeId = 1), base, work))
        assertEquals(Direction.LOOSEN, PlaceModes.editDirection(office, office.copy(modeId = 3), work, base))
        assertEquals(Direction.TIGHTEN, PlaceModes.editDirection(home, home.copy(name = "House"), base, base))
        assertNull(PlaceModes.editDirection(home, home, base, base))
    }

    @Test
    fun `removing a place weighs its mode against the away mode that takes over`() {
        assertEquals(Direction.LOOSEN, PlaceModes.removeDirection(base, away = base, place = work, lastPlace = false))
        assertEquals(Direction.TIGHTEN, PlaceModes.removeDirection(base, away = work, place = base, lastPlace = false))
        // The last one also ends the away mode, so the main settings come back everywhere.
        assertEquals(Direction.LOOSEN, PlaceModes.removeDirection(base, away = work, place = work, lastPlace = true))
        assertEquals(Direction.TIGHTEN, PlaceModes.removeDirection(base, away = base, place = base, lastPlace = true))
        assertEquals(Direction.TIGHTEN, PlaceModes.removeDirection(base, away = loose, place = loose, lastPlace = true))
    }

    @Test
    fun `a stricter away mode applies at once, a looser one waits`() {
        assertEquals(Direction.TIGHTEN, PlaceModes.awayDirection(null, 1, base, work))
        assertEquals(Direction.LOOSEN, PlaceModes.awayDirection(1, null, work, base))
        assertEquals(Direction.TIGHTEN, PlaceModes.awayDirection(3, null, base, base))
        assertNull(PlaceModes.awayDirection(1, 1, work, work))
    }
}
