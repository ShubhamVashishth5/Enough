package app.minimise.places.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceRulesTest {
    /** 0.001° of latitude is about 111.2 m anywhere. */
    private val metresPerMilliDegree = 111.195

    private val home = Place(1, "Home", latitude = 51.5000, longitude = -0.1200, radiusMeters = 200, modeId = 3)
    private val work = Place(2, "Work", latitude = 51.5100, longitude = -0.1200, radiusMeters = 200, modeId = 1)
    private val places = listOf(home, work)

    /** A reading [metres] north of [place]'s centre. */
    private fun northOf(place: Place, metres: Double, accuracy: Float? = 10f, mock: Boolean = false) =
        LocationReading(place.latitude + metres / metresPerMilliDegree / 1000, place.longitude, accuracy, mock)

    @Test
    fun `haversine distances`() {
        assertEquals(111_195.0, Geo.distanceMeters(0.0, 0.0, 1.0, 0.0), 1.0)
        assertEquals(111_195.0, Geo.distanceMeters(0.0, 0.0, 0.0, 1.0), 1.0)
        // London to Paris.
        assertEquals(343_560.0, Geo.distanceMeters(51.5074, -0.1278, 48.8566, 2.3522), 1_000.0)
        assertEquals(0.0, Geo.distanceMeters(51.5, -0.12, 51.5, -0.12), 0.0)
        assertEquals(250.0, Geo.distanceMeters(home.latitude, home.longitude, northOf(home, 250.0).latitude, home.longitude), 0.5)
    }

    @Test
    fun `inside a place is under its radius from the centre`() {
        assertEquals(PlaceDecision.At(home.id), PlaceRules.decide(northOf(home, 0.0), places, currentPlaceId = null))
        assertEquals(PlaceDecision.At(home.id), PlaceRules.decide(northOf(home, 190.0), places, currentPlaceId = null))
        assertEquals(PlaceDecision.At(work.id), PlaceRules.decide(northOf(work, 50.0), places, currentPlaceId = home.id))
    }

    @Test
    fun `at none of the places is away`() {
        assertEquals(PlaceDecision.At(null), PlaceRules.decide(northOf(home, 500.0), places, currentPlaceId = null))
        assertEquals(PlaceDecision.At(null), PlaceRules.decide(northOf(home, 500.0), places, currentPlaceId = home.id))
    }

    @Test
    fun `leaving takes the radius plus the margin, so the edge doesn't flicker`() {
        // 250 m out: outside the 200 m radius, inside the 300 m it takes to leave.
        val edge = northOf(home, 250.0)
        assertEquals(PlaceDecision.At(null), PlaceRules.decide(edge, places, currentPlaceId = null))
        assertEquals(PlaceDecision.At(home.id), PlaceRules.decide(edge, places, currentPlaceId = home.id))
        assertEquals(PlaceDecision.At(null), PlaceRules.decide(northOf(home, 310.0), places, currentPlaceId = home.id))
    }

    @Test
    fun `inside two places at once, the nearest centre wins`() {
        val house = home.copy(radiusMeters = 500)
        val cafe = Place(3, "Café", latitude = home.latitude + 0.0009, longitude = home.longitude, radiusMeters = 100, modeId = 1)
        // 89 m from the house's centre, 11 m from the café's.
        val reading = northOf(home, 89.0)
        assertEquals(PlaceDecision.At(cafe.id), PlaceRules.decide(reading, listOf(house, cafe), currentPlaceId = null))
        assertEquals(PlaceDecision.At(house.id), PlaceRules.decide(northOf(home, -50.0), listOf(house, cafe), currentPlaceId = cafe.id))
    }

    @Test
    fun `a mock reading changes nothing`() {
        assertEquals(PlaceDecision.Ignored(IgnoredReason.MOCK), PlaceRules.decide(northOf(work, 0.0, mock = true), places, currentPlaceId = home.id))
    }

    @Test
    fun `a reading rougher than a place it could be in changes nothing`() {
        assertEquals(PlaceDecision.Ignored(IgnoredReason.INACCURATE), PlaceRules.decide(northOf(home, 0.0, accuracy = 300f), places, null))
        assertEquals(PlaceDecision.Ignored(IgnoredReason.INACCURATE), PlaceRules.decide(northOf(home, 400.0, accuracy = 250f), places, home.id))
        assertEquals(PlaceDecision.Ignored(IgnoredReason.INACCURATE), PlaceRules.decide(northOf(home, 0.0, accuracy = null), places, null))
        // Far from every place, a rough reading still says the phone is at none of them.
        assertEquals(PlaceDecision.At(null), PlaceRules.decide(northOf(home, 5_000.0, accuracy = 300f), places, null))
        // As accurate as the radius is good enough.
        assertEquals(PlaceDecision.At(home.id), PlaceRules.decide(northOf(home, 0.0, accuracy = 200f), places, null))
    }

    @Test
    fun `radius choices go up to a kilometre`() {
        assertTrue(PlaceRules.RADII.first() == 100 && PlaceRules.RADII.last() == 1000)
        assertTrue(200 in PlaceRules.RADII)
    }
}
