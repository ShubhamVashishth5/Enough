package app.minimise.core.ui

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.minimise.R
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * Picks a time of day in two taps: the hours and the minutes five apart, all on one screen, with nothing
 * to drag. On a 12-hour phone, AM or PM and then one of twelve hours. − and + beside the time move it a
 * minute, and keep moving it while held, for a time between the marks.
 */
@Composable
fun TimeDialog(initial: LocalTime, onPicked: (LocalTime) -> Unit, onDismiss: () -> Unit) {
    var hour by rememberSaveable { mutableIntStateOf(initial.hour) }
    var minute by rememberSaveable { mutableIntStateOf(initial.minute) }
    val is24Hour = DateFormat.is24HourFormat(LocalContext.current)
    // Reads the time afresh, for the steps of a held − or +.
    fun moveMinutes(by: Long) {
        val moved = LocalTime.of(hour, minute).plusMinutes(by)
        hour = moved.hour
        minute = moved.minute
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            // Pulled left so the − sits on the edge the grid starts from, not its touch area.
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.offset(x = (-12).dp)) {
                RepeatingIconButton(onStep = { moveMinutes(-1) }) {
                    Icon(painter = painterResource(R.drawable.ic_remove), contentDescription = stringResource(R.string.a11y_time_minute_earlier))
                }
                Text(text = timeText(LocalTime.of(hour, minute)), style = MaterialTheme.typography.headlineLarge)
                RepeatingIconButton(onStep = { moveMinutes(1) }) {
                    Icon(painter = painterResource(R.drawable.ic_add), contentDescription = stringResource(R.string.a11y_time_minute_later))
                }
            }
        },
        text = {
            Column {
                val pm = hour >= 12
                if (!is24Hour) {
                    GridRow(modifier = Modifier.padding(bottom = 4.dp).selectableGroup()) {
                        listOf(false, true).forEach { half ->
                            val text = TimeGrid.periodText(pm = half)
                            Cell(text = text, description = text, selected = pm == half, onClick = { hour = hour % 12 + if (half) 12 else 0 })
                        }
                    }
                }
                Column(modifier = Modifier.selectableGroup()) {
                    TimeGrid.hourRows(is24Hour).forEachIndexed { index, row ->
                        // In 24 hours, a little space between the morning and the afternoon.
                        val top = if (index == TimeGrid.MIDDAY_ROW) 8.dp else 0.dp
                        GridRow(modifier = Modifier.padding(top = top)) {
                            row.forEach { shown ->
                                val h = if (is24Hour) shown else shown + if (pm) 12 else 0
                                Cell(
                                    text = TimeGrid.hourText(shown, is24Hour),
                                    description = timeText(LocalTime.of(h, 0)),
                                    selected = h == hour,
                                    onClick = { hour = h },
                                )
                            }
                        }
                    }
                }
                Column(modifier = Modifier.padding(top = 16.dp).selectableGroup()) {
                    TimeGrid.MINUTES.chunked(TimeGrid.COLUMNS).forEach { minutes ->
                        GridRow {
                            minutes.forEach { m ->
                                Cell(
                                    text = TimeGrid.minuteText(m),
                                    description = stringResource(R.string.a11y_time_minutes, m),
                                    selected = m == minute,
                                    onClick = { minute = m },
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onPicked(LocalTime.of(hour, minute)) }) { Text(stringResource(R.string.window_set)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.swap_cancel)) } },
    )
}

@Composable
private fun GridRow(modifier: Modifier = Modifier, cells: @Composable RowScope.() -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier.height(CELL_HEIGHT)) { cells() }
}

/** One choice: white with black text when it's the one picked, as the app's other choices are. */
@Composable
private fun RowScope.Cell(text: String, description: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .padding(2.dp)
            .clip(CircleShape)
            .background(if (selected) colors.onSurface else Color.Transparent)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = description },
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = if (selected) colors.surface else colors.onSurface,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

/** How [TimeDialog] lays out the day: rows of six hours, and the minutes five apart. */
internal object TimeGrid {
    const val COLUMNS = 6

    /** The 24-hour row that starts the afternoon, set a little apart. */
    const val MIDDAY_ROW = 2

    val MINUTES: List<Int> = (0 until 60 step 5).toList()

    /** 0–23 in four rows; on a 12-hour phone 0–11 in two, the hours of the half picked, 0 shown as 12. */
    fun hourRows(is24Hour: Boolean): List<List<Int>> = (0 until if (is24Hour) 24 else 12).chunked(COLUMNS)

    // Formatters are made on each call, as timeText's are, so they follow a change of language.

    /** "17", or "5" on a 12-hour phone, where AM or PM is picked apart. */
    fun hourText(hour: Int, is24Hour: Boolean): String =
        LocalTime.of(hour, 0).format(DateTimeFormatter.ofPattern(if (is24Hour) "HH" else "h"))

    /** ":05": the colon tells the minutes from the hours. */
    fun minuteText(minute: Int): String = LocalTime.of(0, minute).format(DateTimeFormatter.ofPattern(":mm"))

    /** "AM" or "PM", in the phone's language. */
    fun periodText(pm: Boolean): String = (if (pm) LocalTime.NOON else LocalTime.MIDNIGHT).format(DateTimeFormatter.ofPattern("a"))
}

private val CELL_HEIGHT = 44.dp
