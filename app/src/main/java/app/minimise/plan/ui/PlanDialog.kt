package app.minimise.plan.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.minimise.R
import app.minimise.core.ui.SettingsRow
import app.minimise.core.ui.TimeDialog
import app.minimise.core.ui.durationText
import app.minimise.core.ui.timeText
import java.time.Duration
import java.time.LocalTime
import kotlin.time.toKotlinDuration

/** Writes a new plan or changes one: what, when it starts and when it ends. */
@Composable
fun PlanDialog(
    draft: PlanDraft,
    onTitleChange: (String) -> Unit,
    onStartPicked: (LocalTime) -> Unit,
    onEndPicked: (LocalTime) -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
    onAddAlongside: () -> Unit,
    onDismiss: () -> Unit,
) {
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    val length = durationText(Duration.between(draft.start, draft.end).toKotlinDuration())
    val end = timeText(draft.end.toLocalTime())
    val endSummary = if (draft.end.toLocalDate() > draft.start.toLocalDate()) {
        stringResource(R.string.plan_ends_next_day, end, length)
    } else {
        stringResource(R.string.plan_ends_summary, end, length)
    }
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
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).padding(bottom = 8.dp),
                )
                SettingsRow(title = stringResource(R.string.plan_starts), summary = timeText(draft.start.toLocalTime()), onClick = { picking = START })
                SettingsRow(title = stringResource(R.string.plan_ends), summary = endSummary, onClick = { picking = END })
                if (!draft.isNew) {
                    // Pulled left so the words, not their touch area, line up with the rows above.
                    TextButton(onClick = onAddAlongside, modifier = Modifier.offset(x = (-12).dp)) { Text(stringResource(R.string.plan_add_alongside)) }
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

private const val START = "start"
private const val END = "end"
