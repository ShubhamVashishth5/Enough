package app.minimise.places.domain

import app.minimise.modes.domain.ModeValues
import app.minimise.modes.domain.Strictness
import app.minimise.modes.domain.compare
import app.minimise.settings.domain.Direction
import java.time.Instant
import java.time.LocalDate

/** Which mode the phone's place calls for, and how changing places or the away mode compares. */
object PlaceModes {
    /**
     * The last fix, while it still counts: until the usage day it was confirmed in ends. After that no place
     * is known until a reading says where the phone is.
     */
    fun currentFix(fix: PlaceFix?, now: Instant, dayOf: (Instant) -> LocalDate): PlaceFix? =
        fix?.takeIf { dayOf(it.confirmedAt) == dayOf(now) }

    /**
     * The mode [fix] calls for: its place's mode, or [awayModeId] at none of them (null there means the main
     * settings). Null when no place is known or there are no places.
     */
    fun modeIdFor(fix: PlaceFix?, places: List<Place>, awayModeId: Long?): Long? {
        if (fix == null || places.isEmpty()) return null
        // A fix naming a place that's gone is at none of them, as far as the places left can tell.
        return places.firstOrNull { it.id == fix.placeId }?.modeId ?: awayModeId
    }

    /**
     * Adding a place: where it is, its mode takes over from the away mode, since that's what applies there
     * now. The first place also brings the away mode in everywhere else, in place of the main settings.
     */
    fun addDirection(base: ModeValues, away: ModeValues, place: ModeValues, firstPlace: Boolean): Direction =
        if (firstPlace) worst(step(base, place), step(base, away)) else step(away, place)

    /**
     * Editing a place. Moving it or changing its radius always waits, so the office can't be dragged over
     * the house. A new mode is weighed against the old one; a new name alone changes no rule. Null when
     * nothing changes.
     */
    fun editDirection(old: Place, new: Place, oldMode: ModeValues, newMode: ModeValues): Direction? = when {
        old.latitude != new.latitude || old.longitude != new.longitude || old.radiusMeters != new.radiusMeters -> Direction.LOOSEN
        old.modeId != new.modeId -> step(oldMode, newMode)
        old.name != new.name -> Direction.TIGHTEN
        else -> null
    }

    /**
     * Removing a place: the away mode takes over there. Removing the last one also ends the away mode
     * everywhere else, so the main settings come back.
     */
    fun removeDirection(base: ModeValues, away: ModeValues, place: ModeValues, lastPlace: Boolean): Direction =
        if (lastPlace) worst(step(place, base), step(away, base)) else step(place, away)

    /** Going from one away mode to another. Null when it's the same one. */
    fun awayDirection(oldId: Long?, newId: Long?, old: ModeValues, new: ModeValues): Direction? =
        if (oldId == newId) null else step(old, new)

    /** Stricter or the same applies now; looser, even in part, waits. */
    private fun step(from: ModeValues, to: ModeValues): Direction = when (compare(from, to)) {
        Strictness.STRICTER, Strictness.SAME -> Direction.TIGHTEN
        Strictness.LOOSER, Strictness.MIXED -> Direction.LOOSEN
    }

    private fun worst(a: Direction, b: Direction): Direction =
        if (a == Direction.LOOSEN || b == Direction.LOOSEN) Direction.LOOSEN else Direction.TIGHTEN
}
