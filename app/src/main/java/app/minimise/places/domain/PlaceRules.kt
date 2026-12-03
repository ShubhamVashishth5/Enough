package app.minimise.places.domain

import app.minimise.core.Defaults
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Distances on the Earth's surface. Plain Kotlin, since Location.distanceTo can't run in unit tests. */
object Geo {
    /** Mean Earth radius, as the haversine formula usually takes it. */
    private const val EARTH_RADIUS_METERS = 6_371_008.8

    /** Great-circle distance in metres (haversine). Good to well under a metre at the sizes places have. */
    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).let { it * it } +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).let { it * it }
        return 2 * EARTH_RADIUS_METERS * asin(min(1.0, sqrt(a)))
    }
}

/** What one reading says about where the phone is. */
sealed interface PlaceDecision {
    /** Inside [placeId], or at none of the places when it's null. */
    data class At(val placeId: Long?) : PlaceDecision

    /** The reading can't be trusted for this; whatever was known before stays. */
    data class Ignored(val reason: IgnoredReason) : PlaceDecision
}

enum class IgnoredReason {
    /** Marked as coming from a mock location app. */
    MOCK,

    /** Less accurate than the radius of a place it might be in. */
    INACCURATE,
}

object PlaceRules {
    /** The radius choices offered for a place, in metres. */
    val RADII: List<Int> = listOf(100, 200, 300, 500, 1000)

    /**
     * Which place [reading] is in. Inside means closer to the centre than the radius; leaving the place the
     * phone was last at ([currentPlaceId]) takes the radius plus [Defaults.PLACE_EXIT_MARGIN], so standing
     * at the edge doesn't flicker. Inside two places at once, the nearest centre wins.
     *
     * A mock reading changes nothing, and nor does one less accurate than the radius of a place it could be
     * inside: it can't tell that place from the street outside.
     */
    fun decide(reading: LocationReading, places: List<Place>, currentPlaceId: Long?): PlaceDecision {
        if (reading.isMock) return PlaceDecision.Ignored(IgnoredReason.MOCK)
        val accuracy = reading.accuracyMeters?.toDouble() ?: Double.MAX_VALUE
        val distances = places.associateWith { Geo.distanceMeters(reading.latitude, reading.longitude, it.latitude, it.longitude) }
        fun reach(place: Place): Double =
            place.radiusMeters + if (place.id == currentPlaceId) Defaults.PLACE_EXIT_MARGIN_METERS.toDouble() else 0.0
        // Places the phone could be inside, given how far off the reading may be.
        val possible = distances.filter { (place, distance) -> distance - accuracy < reach(place) }.keys
        if (possible.any { accuracy > it.radiusMeters }) return PlaceDecision.Ignored(IgnoredReason.INACCURATE)
        val inside = distances.filter { (place, distance) -> distance < reach(place) }
        return PlaceDecision.At(inside.minByOrNull { it.value }?.key?.id)
    }
}
