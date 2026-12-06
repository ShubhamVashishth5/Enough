package app.minimise.plan.domain

import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** One row of the day: plans drawn to scale, or a stretch with nothing planned folded into one line. */
sealed interface PlanRow {
    val from: LocalDateTime
    val until: LocalDateTime

    val minutes: Long get() = Duration.between(from, until).toMinutes()

    fun contains(time: LocalDateTime): Boolean = time >= from && time < until

    /** At least [PlanRows.FOLD_MINUTES] with nothing planned. */
    data class Free(override val from: LocalDateTime, override val until: LocalDateTime) : PlanRow

    /** Plans close together, with the shorter gaps between them kept to scale. */
    data class Busy(override val from: LocalDateTime, override val until: LocalDateTime, val plans: List<Plan>) : PlanRow
}

/**
 * The day as rows, so it fits on one screen: plans less than [FOLD_MINUTES] apart share a row drawn to
 * scale, and each longer stretch with nothing planned becomes one short row. A day with nothing planned
 * is a single row.
 */
object PlanRows {
    /** Gaps at least this long fold into a row of their own. */
    const val FOLD_MINUTES = 60L

    /** Where a plan added to a free morning starts, when the morning has room for it. */
    val MORNING: LocalTime = LocalTime.of(9, 0)

    fun of(day: PlanDay, plans: List<Plan>): List<PlanRow> {
        val inDay = plans.filter { it.overlaps(day.from, day.until) }.sortedWith(compareBy<Plan> { it.start }.thenBy { it.end })
        if (inDay.isEmpty()) return listOf(PlanRow.Free(day.from, day.until))

        val groups = mutableListOf<Group>()
        for (plan in inDay) {
            val start = maxOf(plan.start, day.from)
            val end = minOf(plan.end, day.until)
            val last = groups.lastOrNull()
            if (last != null && minutesBetween(last.until, start) < FOLD_MINUTES) {
                last.until = maxOf(last.until, end)
                last.plans += plan
            } else {
                groups += Group(start, end, mutableListOf(plan))
            }
        }
        // A short gap at either end of the day stays with the plans beside it.
        groups.first().let { if (minutesBetween(day.from, it.from) < FOLD_MINUTES) it.from = day.from }
        groups.last().let { if (minutesBetween(it.until, day.until) < FOLD_MINUTES) it.until = day.until }

        val rows = mutableListOf<PlanRow>()
        var at = day.from
        for (group in groups) {
            if (group.from > at) rows += PlanRow.Free(at, group.from)
            rows += PlanRow.Busy(group.from, group.until, group.plans.toList())
            at = group.until
        }
        if (at < day.until) rows += PlanRow.Free(at, day.until)
        return rows
    }

    /**
     * Where a plan added from a free row starts. Under way: the next full hour, or failing that the next
     * quarter hour, or now. The stretch that opens the day: 9:00 if it's in it, else an hour before the
     * plans after it. Any other: when it starts, straight after the plans before it.
     */
    fun startFor(row: PlanRow.Free, day: PlanDay, now: LocalDateTime?): LocalDateTime {
        if (now != null && row.contains(now)) {
            val minute = now.truncatedTo(ChronoUnit.MINUTES)
            val nextHour = now.truncatedTo(ChronoUnit.HOURS).plusHours(1)
            val nextQuarter = minute.minusMinutes(minute.minute % QUARTER).plusMinutes(QUARTER)
            return listOf(nextHour, nextQuarter).firstOrNull { it < row.until } ?: minute
        }
        if (row.from == day.from) {
            val morning = day.at(MORNING)
            return if (row.contains(morning)) morning else maxOf(row.from, row.until.minusMinutes(FOLD_MINUTES))
        }
        return row.from
    }

    /** The time [minutesIn] minutes into [row], back to the quarter hour, for a tap on its empty space. */
    fun timeIn(row: PlanRow, minutesIn: Long): LocalDateTime {
        val time = row.from.plusMinutes(minutesIn.coerceIn(0, row.minutes)).truncatedTo(ChronoUnit.MINUTES)
        return maxOf(row.from, time.minusMinutes(time.minute % QUARTER))
    }

    private fun minutesBetween(from: LocalDateTime, until: LocalDateTime): Long = Duration.between(from, until).toMinutes()

    private const val QUARTER = 15L

    private class Group(var from: LocalDateTime, var until: LocalDateTime, val plans: MutableList<Plan>)
}
