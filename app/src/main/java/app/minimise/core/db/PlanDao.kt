package app.minimise.core.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import java.time.LocalDateTime
import kotlinx.coroutines.flow.Flow

@Dao
interface PlanDao {
    /** Plans overlapping [from, until), earliest first. */
    @Query("SELECT * FROM plans WHERE startsAt < :until AND endsAt > :from ORDER BY startsAt, endsAt")
    fun observeOverlapping(from: LocalDateTime, until: LocalDateTime): Flow<List<PlanEntity>>

    /** Plans still to end after [time], earliest first. */
    @Query("SELECT * FROM plans WHERE endsAt > :time ORDER BY startsAt, endsAt")
    suspend fun endingAfter(time: LocalDateTime): List<PlanEntity>

    @Query("SELECT COUNT(*) FROM plans WHERE title = :title AND startsAt = :start AND endsAt = :end")
    suspend fun countSame(title: String, start: LocalDateTime, end: LocalDateTime): Int

    @Insert
    suspend fun insert(plan: PlanEntity): Long

    /** Adds each of [plans] not already here with the same title and times, so restoring twice adds nothing. */
    @Transaction
    suspend fun addMissing(plans: List<PlanEntity>) {
        plans.forEach { if (countSame(it.title, it.startsAt, it.endsAt) == 0) insert(it.copy(id = 0)) }
    }

    @Update
    suspend fun update(plan: PlanEntity)

    @Query("DELETE FROM plans WHERE id = :id")
    suspend fun delete(id: Long)
}
