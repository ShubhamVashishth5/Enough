package app.minimise.places.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.minimise.R
import app.minimise.core.prefs.Settings
import app.minimise.places.domain.Place
import app.minimise.places.domain.PlaceCheck
import app.minimise.places.domain.PlaceModes
import java.time.Instant
import java.time.LocalDate

/** Where the last reading put the phone, as Places shows it. */
sealed interface PlaceWhere {
    data class At(val name: String) : PlaceWhere

    data object Away : PlaceWhere

    /** No reading yet today. */
    data object Unknown : PlaceWhere

    companion object {
        fun of(settings: Settings, places: List<Place>, now: Instant, dayOf: (Instant) -> LocalDate): PlaceWhere {
            val fix = PlaceModes.currentFix(settings.placeFix, now, dayOf) ?: return Unknown
            return fix.placeId?.let { id -> places.firstOrNull { it.id == id }?.let { At(it.name) } } ?: Away
        }
    }
}

/** Where the phone is, then why the last check couldn't tell, if it couldn't. */
@Composable
fun placeStatusText(where: PlaceWhere, lastCheck: PlaceCheck): String {
    val place = when (where) {
        is PlaceWhere.At -> stringResource(R.string.places_now_at, where.name)
        PlaceWhere.Away -> stringResource(R.string.places_now_away)
        PlaceWhere.Unknown -> stringResource(R.string.places_now_unknown)
    }
    val problem = when (lastCheck) {
        PlaceCheck.NONE, PlaceCheck.OK -> null
        PlaceCheck.NEEDS_PRECISE -> stringResource(R.string.places_check_needs_precise)
        PlaceCheck.LOCATION_OFF -> stringResource(R.string.places_check_location_off)
        PlaceCheck.NO_FIX -> stringResource(R.string.places_check_no_fix)
        PlaceCheck.MOCK -> stringResource(R.string.places_check_mock)
        PlaceCheck.INACCURATE -> stringResource(R.string.places_check_inaccurate)
    }
    return listOfNotNull(place, problem).joinToString("\n")
}
