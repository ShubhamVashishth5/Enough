package app.minimise.modes.domain

import app.minimise.core.time.DayBoundary
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import kotlin.time.Duration.Companion.hours
import kotlin.time.toJavaDuration

/**
 * How long a mode turned on by hand lasts: the choices of the "until when?" dialog, which a mode sticker
 * keeps too. Every one ends, so a pick never lasts until changed.
 */
sealed interface ModeLength {
    data class ForHours(val hours: Int) : ModeLength

    /** Until the next [time]: later today, or tomorrow if it has passed. */
    data class UntilTime(val time: LocalTime) : ModeLength

    /** Until the usage day ends. */
    data object UntilReset : ModeLength

    // TODO(question): now that places exist (5.3), also "until I leave this place"?

    /** When a pick made at [now] ends. */
    fun endAt(now: Instant, zone: ZoneId, dayBoundary: DayBoundary): Instant = when (this) {
        is ForHours -> now.plus(hours.hours.toJavaDuration())
        is UntilTime -> {
            val today = now.atZone(zone).toLocalDate()
            today.atTime(time).atZone(zone).toInstant().takeIf { it.isAfter(now) }
                ?: today.plusDays(1).atTime(time).atZone(zone).toInstant()
        }
        UntilReset -> dayBoundary.endOf(dayBoundary.dayOf(now))
    }

    companion object {
        /** The "For N hours" choices. */
        val PICK_HOURS: List<Int> = listOf(1, 2, 4)
    }
}
