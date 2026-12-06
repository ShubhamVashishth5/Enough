package app.minimise.plan.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.minimise.R
import app.minimise.core.ui.RepeatingIconButton
import app.minimise.core.ui.TimeDialog
import app.minimise.core.ui.durationText
import app.minimise.core.ui.timeText
import java.time.LocalTime
import kotlin.time.Duration.Companion.minutes

/**
 * Writes a new plan or changes one: what, when it starts and how long it lasts. − and + move the whole
 * plan five minutes at a time, and keep moving it while held; the length is one tap; tapping a time
 * opens the clock for anything else.
 */
@Composable
fun PlanDialog(
    draft: PlanDraft,
    onTitleChange: (String) -> Unit,
    onStartPicked: (LocalTime) -> Unit,
    onStartNudged: (later: Boolean) -> Unit,
    onLengthPicked: (minutes: Long) -> Unit,
    onEndPicked: (LocalTime) -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
    onAddAlongside: () -> Unit,
    onDismiss: () -> Unit,
) {
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    val end = timeText(draft.end.toLocalTime())
    val length = durationText(draft.minutes.minutes)
    val endSummary = if (draft.end.toLocalDate() > draft.start.toLocalDate()) {
        stringResource(R.string.plan_ends_next_day, end, length)
    } else {
        stringResource(R.string.plan_ends_summary, end, length)
    }
    val labels = listOf(stringResource(R.string.plan_starts), stringResource(R.string.plan_ends))
    val labelWidth = labelWidth(labels)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (draft.isNew) R.string.plan_new else R.string.plan_change)) },
        text = {
            val focus = remember { FocusRequester() }
            Column {
                OutlinedTextField(
                    value = draft.title,
                    onValueChange = onTitleChange,
                    singleLine = true,
                    label = { Text(stringResource(R.string.plan_what)) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (draft.canSave) onSave() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).padding(bottom = 12.dp),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FieldLabel(labels[0], labelWidth)
                    RepeatingIconButton(onStep = { onStartNudged(false) }, modifier = Modifier.offset(x = (-12).dp)) {
                        Icon(painter = painterResource(R.drawable.ic_remove), contentDescription = stringResource(R.string.a11y_plan_earlier))
                    }
                    TimeValue(timeText(draft.start.toLocalTime()), modifier = Modifier.offset(x = (-12).dp), onClick = { picking = START })
                    RepeatingIconButton(onStep = { onStartNudged(true) }, modifier = Modifier.offset(x = (-12).dp)) {
                        Icon(painter = painterResource(R.drawable.ic_add), contentDescription = stringResource(R.string.a11y_plan_later))
                    }
                }
                // The lengths, one tap each; the one the plan has is filled in. "Ends" below says it in words.
                val chipColors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.onSurface,
                    selectedLabelColor = MaterialTheme.colorScheme.surface,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlanDraft.LENGTHS.forEach { minutes ->
                        FilterChip(
                            selected = draft.minutes == minutes,
                            onClick = { onLengthPicked(minutes) },
                            label = { Text(durationText(minutes.minutes)) },
                            colors = chipColors,
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    FieldLabel(labels[1], labelWidth)
                    TimeValue(endSummary, onClick = { picking = END })
                }
                if (!draft.isNew) {
                    // Pulled left so the words, not their touch area, line up with the rows above.
                    TextButton(onClick = onAddAlongside, modifier = Modifier.padding(top = 8.dp).offset(x = (-12).dp)) {
                        Text(stringResource(R.string.plan_add_alongside))
                    }
                    TextButton(onClick = onDelete, modifier = Modifier.offset(x = (-12).dp)) { Text(stringResource(R.string.plan_delete)) }
                }
            }
            // Straight to typing when the plan is new.
            if (draft.isNew) LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = { TextButton(onClick = onSave, enabled = draft.canSave) { Text(stringResource(R.string.plan_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.swap_cancel)) } },
    )
    when (picking) {
        START -> TimeDialog(draft.start.toLocalTime(), onPicked = { onStartPicked(it); picking = null }, onDismiss = { picking = null })
        END -> TimeDialog(draft.end.toLocalTime(), onPicked = { onEndPicked(it); picking = null }, onDismiss = { picking = null })
    }
}

@Composable
private fun FieldLabel(text: String, width: Dp, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.width(width),
    )
}

/** A time, tapped for the clock. */
@Composable
private fun TimeValue(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.a11y_plan_pick_time), onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 4.dp),
    )
}

/** Wide enough for the longer of "Starts" and "Ends", and a gap. */
@Composable
private fun labelWidth(labels: List<String>): Dp {
    val style = MaterialTheme.typography.bodyMedium
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(labels, style, density) {
        with(density) { labels.maxOf { measurer.measure(it, style).size.width }.toDp() } + 12.dp
    }
}

private const val START = "start"
private const val END = "end"
