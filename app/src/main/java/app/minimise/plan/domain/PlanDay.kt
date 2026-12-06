package app.minimise.plan.domain

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * One day of the planner. It runs from the time a new day starts (04:00 unless the user changed it) to
 * the same time the next morning, like tasks and the budget, so 01:00 belongs to the evening before.
 */
data class PlanDay(val date: LocalDate, val dayStart: LocalTime) {
    val from: LocalDateTime get() = date.atTime(dayStart)
    val until: LocalDateTime get() = from.plusDays(1)

    /** [time] on this day: before the day starts means after midnight, at the end of it. */
    fun at(time: LocalTime): LocalDateTime = if (time < dayStart) date.plusDays(1).atTime(time) else date.atTime(time)

    /** How far into the day [time] is, held to the day's 24 hours. */
    fun minutesInto(time: LocalDateTime): Long = Duration.between(from, time).toMinutes().coerceIn(0, MINUTES)

    fun contains(time: LocalDateTime): Boolean = time >= from && time < until

    fun next(): PlanDay = copy(date = date.plusDays(1))

    fun previous(): PlanDay = copy(date = date.minusDays(1))

    companion object {
        const val HOURS = 24
        const val MINUTES = HOURS * 60L

        /** The day [time] belongs to: before the day starts, it's still the day before's. */
        fun of(time: LocalDateTime, dayStart: LocalTime): PlanDay =
            PlanDay(if (time.toLocalTime() < dayStart) time.toLocalDate().minusDays(1) else time.toLocalDate(), dayStart)

        /** The first [time] after [start]: an end earlier in the day than the start is the next day's. */
        fun endAfter(start: LocalDateTime, time: LocalTime): LocalDateTime {
            val sameDay = start.toLocalDate().atTime(time)
            return if (sameDay > start) sameDay else sameDay.plusDays(1)
        }
    }
}
