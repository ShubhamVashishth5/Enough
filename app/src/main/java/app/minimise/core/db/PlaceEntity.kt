package app.minimise.core.db

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A saved place: a centre, a radius in metres and the mode it turns on. Coordinates stay in this table;
 * they never go into the event log or a backup.
 */
@Entity(tableName = "places")
data class PlaceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Int,
    val modeId: Long,
)
