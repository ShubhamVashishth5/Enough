package app.minimise.stickers.ui

import android.nfc.NfcAdapter
import android.nfc.Tag
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.minimise.BuildConfig
import app.minimise.R
import app.minimise.core.ui.ScreenScaffold
import app.minimise.core.ui.SettingsRow
import app.minimise.core.ui.TimeDialog
import app.minimise.core.ui.dayStartText
import app.minimise.core.ui.timeText
import app.minimise.keys.ui.nfcReady
import app.minimise.modes.domain.ModeLength
import app.minimise.stickers.data.WriteResult
import java.time.LocalTime
import timber.log.Timber

/** True when the phone has NFC at all, on or off. Without it, mode stickers are hidden, like the NFC key. */
fun hasNfc(context: android.content.Context): Boolean = NfcAdapter.getDefaultAdapter(context) != null

@Composable
fun ModeStickersRoute(viewModel: ModeStickersViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    ScreenScaffold(title = stringResource(R.string.stickers_title), scrollable = true) {
        Text(
            text = stringResource(R.string.stickers_explainer),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        if (!nfcReady()) {
            Text(
                text = stringResource(if (hasNfc(context)) R.string.stickers_nfc_off else R.string.stickers_no_nfc),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        }
        state.rows.forEach { row ->
            SettingsRow(
                title = row.sticker.label,
                summary = listOfNotNull(
                    stringResource(
                        R.string.sticker_summary,
                        row.modeName ?: stringResource(R.string.sticker_mode_removed),
                        lengthText(row.sticker.length),
                    ),
                    stringResource(R.string.sticker_is_key).takeIf { row.isKey },
                ).joinToString("\n"),
                onClick = { viewModel.onRemove(row) },
            )
        }
        state.paired?.let {
            Text(stringResource(R.string.sticker_paired, it), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 8.dp))
        }
        state.debugTagHex?.let {
            Text(stringResource(R.string.debug_sticker_id, it), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 4.dp))
        }
        TextButton(onClick = viewModel::onPair, enabled = nfcReady() || BuildConfig.DEBUG) {
            Text(stringResource(R.string.stickers_pair), style = MaterialTheme.typography.titleMedium)
        }
    }

    state.draft?.let { draft ->
        if (draft.holding) {
            HoldDialog(draft, onTag = viewModel::onTag, onDebugPretend = viewModel::onDebugPretend, onDismiss = viewModel::onDismiss)
        } else {
            ChooseDialog(
                draft = draft,
                state = state,
                onLabel = viewModel::onLabelChange,
                onMode = viewModel::onModeChange,
                onLength = viewModel::onLengthChange,
                onNext = viewModel::onNext,
                onDismiss = viewModel::onDismiss,
            )
        }
    }
    state.confirmingRemoval?.let { row ->
        AlertDialog(
            onDismissRequest = viewModel::onRemoveDismissed,
            title = { Text(stringResource(R.string.sticker_remove_title, row.sticker.label)) },
            text = { Text(stringResource(R.string.sticker_remove_body)) },
            confirmButton = { TextButton(onClick = viewModel::onRemoveConfirmed) { Text(stringResource(R.string.sticker_remove)) } },
            dismissButton = { TextButton(onClick = viewModel::onRemoveDismissed) { Text(stringResource(R.string.swap_cancel)) } },
        )
    }
}

/** "For 2 hours", "Until 18:00" or "Until the day resets (4:00 AM)". */
@Composable
fun lengthText(length: ModeLength): String = when (length) {
    is ModeLength.ForHours -> pluralStringResource(R.plurals.mode_until_hours, length.hours, length.hours)
    is ModeLength.UntilTime -> stringResource(R.string.sticker_until_time, timeText(length.time))
    ModeLength.UntilReset -> stringResource(R.string.mode_until_reset, dayStartText())
}

/** What the sticker turns on, for how long, and what it's called. */
@Composable
private fun ChooseDialog(
    draft: StickerDraft,
    state: ModeStickersUiState,
    onLabel: (String) -> Unit,
    onMode: (Long) -> Unit,
    onLength: (ModeLength) -> Unit,
    onNext: () -> Unit,
    onDismiss: () -> Unit,
) {
    var pickingTime by rememberSaveable { mutableStateOf(false) }
    if (pickingTime) {
        TimeDialog(
            initial = (draft.length as? ModeLength.UntilTime)?.time ?: LocalTime.of(18, 0),
            onPicked = { pickingTime = false; onLength(ModeLength.UntilTime(it)) },
            onDismiss = { pickingTime = false },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.stickers_pair)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = stringResource(R.string.sticker_mode),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
                state.modes.forEach { mode ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = mode.id == draft.modeId, onClick = { onMode(mode.id) }, role = Role.RadioButton),
                    ) {
                        RadioButton(selected = mode.id == draft.modeId, onClick = null)
                        Text(mode.name, style = MaterialTheme.typography.bodyLarge)
                    }
                }
                Text(
                    text = stringResource(R.string.sticker_length),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ModeLength.PICK_HOURS.forEach { hours ->
                        val length = ModeLength.ForHours(hours)
                        FilterChip(selected = draft.length == length, onClick = { onLength(length) }, label = { Text(lengthText(length)) })
                    }
                    FilterChip(
                        selected = draft.length == ModeLength.UntilReset,
                        onClick = { onLength(ModeLength.UntilReset) },
                        label = { Text(lengthText(ModeLength.UntilReset)) },
                    )
                    FilterChip(
                        selected = draft.length is ModeLength.UntilTime,
                        onClick = { pickingTime = true },
                        label = { Text((draft.length as? ModeLength.UntilTime)?.let { lengthText(it) } ?: stringResource(R.string.mode_until_time)) },
                    )
                }
                OutlinedTextField(
                    value = draft.label,
                    onValueChange = onLabel,
                    singleLine = true,
                    label = { Text(stringResource(R.string.sticker_label)) },
                    placeholder = { Text(state.modes.firstOrNull { it.id == draft.modeId }?.name.orEmpty()) },
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = onNext, enabled = draft.modeId != null) { Text(stringResource(R.string.sticker_next)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.swap_cancel)) } },
    )
}

/** Waiting for the sticker, with reader mode on while this is shown, then writing to it. */
@Composable
private fun HoldDialog(draft: StickerDraft, onTag: (Tag) -> Unit, onDebugPretend: () -> Unit, onDismiss: () -> Unit) {
    NfcTagReader(onTag = onTag)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.stickers_pair)) },
        text = {
            Column {
                Text(
                    text = stringResource(if (draft.writing) R.string.sticker_writing else R.string.sticker_hold),
                    style = MaterialTheme.typography.bodyLarge,
                )
                problemText(draft.problem)?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
                }
                if (BuildConfig.DEBUG) {
                    TextButton(onClick = onDebugPretend, modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.debug_sticker_pretend)) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.swap_cancel)) } },
    )
}

@Composable
private fun problemText(problem: WriteResult?): String? = when (problem) {
    null, WriteResult.WRITTEN -> null
    WriteResult.READ_ONLY -> stringResource(R.string.sticker_read_only)
    WriteResult.TOO_SMALL -> stringResource(R.string.sticker_too_small)
    WriteResult.NOT_NDEF -> stringResource(R.string.sticker_not_ndef)
    WriteResult.FAILED -> stringResource(R.string.sticker_write_failed)
}

/**
 * Reader mode while on screen, handing over the whole tag so it can be written. Unlike the key check, it
 * lets Android look for NDEF, which writing needs.
 */
@Composable
private fun NfcTagReader(onTag: (Tag) -> Unit) {
    val activity = LocalActivity.current ?: return
    val latest = rememberUpdatedState(onTag)
    DisposableEffect(activity) {
        val adapter = NfcAdapter.getDefaultAdapter(activity)
        runCatching {
            adapter?.enableReaderMode(
                activity,
                { tag -> activity.runOnUiThread { latest.value(tag) } },
                NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V,
                null,
            )
        }.onFailure { Timber.w(it, "NFC reader mode failed") }
        onDispose { runCatching { adapter?.disableReaderMode(activity) } }
    }
}
