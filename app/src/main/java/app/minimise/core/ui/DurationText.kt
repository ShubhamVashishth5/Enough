package app.minimise.core.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.minimise.R
import kotlin.time.Duration

/** [durationText] outside composition (a toast). */
fun durationText(context: Context, duration: Duration): String {
    val totalMinutes = (duration.inWholeSeconds + 59).coerceAtLeast(0) / 60
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours > 0 && minutes > 0 -> context.getString(R.string.duration_hours_minutes, hours, minutes)
        hours > 0 -> context.getString(R.string.duration_hours, hours)
        minutes > 0 -> context.getString(R.string.duration_minutes, minutes)
        else -> context.getString(R.string.duration_under_a_minute)
    }
}

/** "23 h 59 min", "24 h", "5 min" or "under a minute". Rounds up to the next minute. */
@Composable
fun durationText(duration: Duration): String {
    val totalMinutes = (duration.inWholeSeconds + 59).coerceAtLeast(0) / 60
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours > 0 && minutes > 0 -> stringResource(R.string.duration_hours_minutes, hours, minutes)
        hours > 0 -> stringResource(R.string.duration_hours, hours)
        minutes > 0 -> stringResource(R.string.duration_minutes, minutes)
        else -> stringResource(R.string.duration_under_a_minute)
    }
}

/** The same length as [durationText], written out for TalkBack: "1 hour 5 minutes" rather than "1 h 5 min". */
@Composable
fun durationSpoken(duration: Duration): String {
    val totalMinutes = (duration.inWholeSeconds + 59).coerceAtLeast(0) / 60
    val hours = (totalMinutes / 60).toInt()
    val minutes = (totalMinutes % 60).toInt()
    val hoursText = pluralStringResource(R.plurals.duration_hours_spoken, hours, hours)
    val minutesText = pluralStringResource(R.plurals.duration_minutes_spoken, minutes, minutes)
    return when {
        hours > 0 && minutes > 0 -> stringResource(R.string.duration_spoken_both, hoursText, minutesText)
        hours > 0 -> hoursText
        minutes > 0 -> minutesText
        else -> stringResource(R.string.duration_under_a_minute)
    }
}

/** A pause: "10 s", "2 min" or "1 min 30 s". */
@Composable
fun waitText(duration: Duration): String {
    val minutes = duration.inWholeMinutes
    val seconds = duration.inWholeSeconds % 60
    return when {
        minutes > 0 && seconds > 0 -> stringResource(R.string.wait_minutes_seconds, minutes, seconds)
        minutes > 0 -> stringResource(R.string.duration_minutes, minutes)
        else -> stringResource(R.string.wait_seconds, seconds)
    }
}

/** Vault pause steps in order: "10 s, 20 s, 40 s, 1 min, 2 min". */
@Composable
fun waitStepsText(steps: List<Duration>): String = steps.map { waitText(it) }.joinToString(", ")
