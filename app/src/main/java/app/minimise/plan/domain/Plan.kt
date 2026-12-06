package app.minimise.plan.domain

import java.time.LocalDateTime
import kotlinx.coroutines.flow.Flow

/**
 * Something planned for a stretch of the day: no reminder, nothing to tick off. Times are wall-clock
 * times; [end] is after [start], and may be on the next day.
 *
 * @property id 0 for a plan not saved yet.
 */
data class Plan(val id: Long = 0, val title: String, val start: LocalDateTime, val end: LocalDateTime) {
    fun overlaps(from: LocalDateTime, until: LocalDateTime): Boolean = start < until && end > from

    fun isOnAt(time: LocalDateTime): Boolean = start <= time && end > time

    companion object {
        /** The longest title, in characters. */
        const val MAX_TITLE = 80
    }
}

interface PlanRepository {
    /** Plans overlapping [from, until), earliest first. */
    fun observeOverlapping(from: LocalDateTime, until: LocalDateTime): Flow<List<Plan>>

    /** Adds [plan] when its id is 0, else replaces the saved one. */
    suspend fun save(plan: Plan)

    suspend fun delete(id: Long)

    /** Plans still to end after [time], earliest first. */
    suspend fun endingAfter(time: LocalDateTime): List<Plan>

    /** Adds each of [plans] that isn't here already with the same title and times. */
    suspend fun addMissing(plans: List<Plan>)
}

/**
 * What home shows: the plan going on now and the next one to start. When plans overlap, "now" is the
 * one that started last (lunch inside a working afternoon), and for two starting together, the one that
 * ends first.
 */
data class PlanNow(val now: Plan?, val next: Plan?) {
    companion object {
        fun at(time: LocalDateTime, plans: List<Plan>): PlanNow = PlanNow(
            now = plans.filter { it.isOnAt(time) }.sortedWith(compareByDescending<Plan> { it.start }.thenBy { it.end }).firstOrNull(),
            next = plans.filter { it.start > time }.minWithOrNull(compareBy<Plan> { it.start }.thenBy { it.end }),
        )
    }
}

/**
 * Side-by-side columns for plans that overlap, as in a calendar's day view. Plans that overlap one
 * another, directly or through others, share a group and split its width into [count] columns; each
 * takes the leftmost column free when it starts.
 */
data class Lane(val index: Int, val count: Int)

object PlanLanes {
    /** Each plan's column, in the order of [plans]. */
    fun of(plans: List<Plan>): List<Lane> {
        // Longer first among plans starting together, so the long one keeps the left column.
        val order = plans.indices.sortedWith(compareBy<Int> { plans[it].start }.thenByDescending { plans[it].end })
        val lanes = arrayOfNulls<Lane>(plans.size)
        val group = mutableListOf<Pair<Int, Int>>()
        // Where each column of the current group is free again.
        val columnEnds = mutableListOf<LocalDateTime>()
        var groupEnd = LocalDateTime.MIN

        fun closeGroup() {
            group.forEach { (index, column) -> lanes[index] = Lane(column, columnEnds.size) }
            group.clear()
            columnEnds.clear()
        }

        for (index in order) {
            val plan = plans[index]
            if (group.isNotEmpty() && plan.start >= groupEnd) closeGroup()
            val free = columnEnds.indexOfFirst { it <= plan.start }
            val column = if (free >= 0) free else columnEnds.size
            if (column == columnEnds.size) columnEnds += plan.end else columnEnds[column] = plan.end
            groupEnd = if (group.isEmpty()) plan.end else maxOf(groupEnd, plan.end)
            group += index to column
        }
        closeGroup()
        return lanes.map { requireNotNull(it) }
    }
}
