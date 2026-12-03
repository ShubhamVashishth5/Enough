package app.minimise.places.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.minimise.R
import app.minimise.core.ui.SettingsRow
import app.minimise.core.ui.durationText
import app.minimise.places.domain.PlaceRules

/** The mode editor's "At a place": the mode's places, where the phone is now, and adding one where it is. */
@Composable
fun ModePlacesSection(viewModel: ModePlacesViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var askedBefore by rememberSaveable { mutableStateOf(false) }
    var addAfterAsking by rememberSaveable { mutableStateOf(false) }
    // Android stops showing the dialog after the second no, and then answers at once; from then on only
    // App info can allow it. An answer that fast means no dialog was shown.
    var blocked by rememberSaveable { mutableStateOf(false) }
    var askedAt by remember { mutableLongStateOf(0L) }
    val permissionRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        askedBefore = true
        val precise = granted[Manifest.permission.ACCESS_FINE_LOCATION] == true
        blocked = !precise && SystemClock.elapsedRealtime() - askedAt < NO_DIALOG_MILLIS
        viewModel.onResume()
        if (addAfterAsking && precise) viewModel.onAddHere()
        addAfterAsking = false
    }
    val canAsk = !blocked
    // Android 12 and later ignore a request for precise location alone.
    val askForPrecise = {
        if (canAsk) {
            askedAt = SystemClock.elapsedRealtime()
            permissionRequest.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        } else {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.onResume() }

    Column(modifier = Modifier.padding(top = 16.dp)) {
        Text(
            text = stringResource(R.string.places_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.places_explainer),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        if (!state.precise && (state.anyPlaces || askedBefore)) {
            Text(
                text = stringResource(R.string.places_needs_precise),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(vertical = 4.dp),
            )
            TextButton(onClick = askForPrecise) {
                Text(stringResource(if (canAsk) R.string.places_allow_precise else R.string.permission_open_app_info))
            }
        }
        state.places.forEach { row ->
            val pending = row.pendingIn?.let {
                stringResource(if (row.removing) R.string.schedule_removed_in else R.string.schedule_changes_in, durationText(it))
            }
            SettingsRow(
                title = row.place.name,
                summary = listOfNotNull(stringResource(R.string.place_summary, row.place.radiusMeters), pending).joinToString("\n"),
                onClick = { viewModel.onPlaceTapped(row.place) },
            )
        }
        state.pendingAdds.forEach { pending ->
            SettingsRow(
                title = pending.name,
                summary = stringResource(R.string.place_pending_add, durationText(pending.applyIn)),
                onClick = {},
            )
        }
        if (state.anyPlaces) {
            Text(
                text = placeStatusText(state.where, state.lastCheck),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }
        if (state.savedLater) {
            Text(stringResource(R.string.place_saved_later), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 4.dp))
        }
        if (state.draft == null) LocateProblemText(state.problem, state.roughMeters)
        OutlinedButton(
            onClick = {
                if (state.precise) {
                    viewModel.onAddHere()
                } else {
                    addAfterAsking = true
                    askForPrecise()
                }
            },
            enabled = !state.locating,
            modifier = Modifier.padding(top = 4.dp),
        ) {
            Text(stringResource(if (state.locating && state.draft == null) R.string.places_finding else R.string.places_add_here))
        }
    }

    state.draft?.let { draft ->
        PlaceDialog(
            draft = draft,
            state = state,
            onName = viewModel::onNameChange,
            onRadius = viewModel::onRadiusChange,
            onMode = viewModel::onModeChange,
            onMoveHere = viewModel::onMoveHere,
            onSave = viewModel::onSave,
            onRemove = viewModel::onRemove,
            onDismiss = viewModel::onDraftDismissed,
        )
    }
}

/** A permission answer quicker than this came without a dialog. */
private const val NO_DIALOG_MILLIS = 400L

@Composable
private fun LocateProblemText(problem: LocateProblem?, roughMeters: Int?) {
    val text = when (problem) {
        null -> return
        LocateProblem.LOCATION_OFF -> stringResource(R.string.places_location_off)
        LocateProblem.NO_FIX -> stringResource(R.string.places_no_fix)
        LocateProblem.MOCK -> stringResource(R.string.places_mock)
        LocateProblem.TOO_ROUGH -> stringResource(R.string.places_too_rough, roughMeters ?: 0)
    }
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 4.dp))
}

/** A name, a radius and a mode; an existing place can also be moved to where the phone is, or removed. */
@Composable
private fun PlaceDialog(
    draft: PlaceDraft,
    state: ModePlacesUiState,
    onName: (String) -> Unit,
    onRadius: (Int) -> Unit,
    onMode: (Long) -> Unit,
    onMoveHere: () -> Unit,
    onSave: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (draft.isNew) stringResource(R.string.place_new_title) else draft.name.ifBlank { stringResource(R.string.place_new_title) }) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = draft.name,
                    onValueChange = onName,
                    singleLine = true,
                    label = { Text(stringResource(R.string.place_name_label)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = stringResource(R.string.place_radius),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                )
                val accuracy = draft.accuracyMeters
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlaceRules.RADII.forEach { meters ->
                        FilterChip(
                            selected = draft.radiusMeters == meters,
                            onClick = { onRadius(meters) },
                            enabled = accuracy == null || meters >= accuracy,
                            label = { Text(stringResource(R.string.place_radius_meters, meters)) },
                        )
                    }
                }
                if (accuracy != null && PlaceRules.RADII.first() < accuracy) {
                    Text(
                        text = stringResource(R.string.place_radius_note, accuracy),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = stringResource(R.string.place_mode),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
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
                if (!draft.isNew) {
                    TextButton(onClick = onMoveHere, enabled = !state.locating, modifier = Modifier.padding(top = 8.dp)) {
                        Text(stringResource(if (state.locating) R.string.places_finding else R.string.place_move_here))
                    }
                    if (draft.latitude != null) {
                        Text(stringResource(R.string.place_moved), style = MaterialTheme.typography.bodySmall)
                    }
                    LocateProblemText(state.problem, state.roughMeters)
                    Text(
                        text = stringResource(R.string.place_move_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    TextButton(onClick = onRemove) { Text(stringResource(R.string.place_remove)) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onSave, enabled = draft.name.isNotBlank()) { Text(stringResource(R.string.swap_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.swap_cancel)) } },
    )
}
