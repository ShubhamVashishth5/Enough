package app.minimise.core.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.LocalDateTime

/**
 * Something planned for a time of day. Kept in wall-clock time, so a plan for 18:00 stays at 18:00 when
 * the phone moves to another time zone.
 */
@Entity(tableName = "plans", indices = [Index("startsAt")])
data class PlanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val startsAt: LocalDateTime,
    val endsAt: LocalDateTime,
)
