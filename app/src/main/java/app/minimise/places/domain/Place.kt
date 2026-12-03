package app.minimise.places.domain

import java.time.Instant
import kotlinx.coroutines.flow.Flow

/**
 * A spot the user saved, such as home or the office: a centre and a radius, and the mode that's on while
 * the phone is inside it. A mode can have several places.
 */
data class Place(
    val id: Long,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Int,
    val modeId: Long,
) {
    companion object {
        /** Longest name a place can have. */
        const val MAX_NAME_LENGTH = 30
    }
}

/**
 * Where the phone was found at the last reading, and when that reading came. [placeId] null means it was at
 * none of the places, so the away mode applies. Only a reading changes it; no reading leaves it as it is.
 */
data class PlaceFix(val placeId: Long?, val confirmedAt: Instant)

interface PlaceRepository {
    /** In the order they were added. */
    val places: Flow<List<Place>>

    suspend fun all(): List<Place>

    suspend fun get(id: Long): Place?

    /** Writes directly (adds when id is 0). Only SettingsGuard should call this. */
    suspend fun save(place: Place)

    /** Only SettingsGuard should call this. */
    suspend fun delete(id: Long)
}

/** One location reading, as the place rules need it. */
data class LocationReading(
    val latitude: Double,
    val longitude: Double,
    /** Android's 68% radius in metres; null when the reading didn't say. */
    val accuracyMeters: Float?,
    /** Marked as coming from a mock location app. */
    val isMock: Boolean,
)
