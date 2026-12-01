package app.minimise.apps.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.minimise.R
import app.minimise.apps.domain.AppEntry
import app.minimise.core.Defaults
import app.minimise.core.ui.waitText
import kotlin.time.Duration

/**
 * Picks the shortest pause one Vault app ever gets: none, so it follows the day's steps alone, or one of
 * [Defaults.VAULT_WAITS].
 */
@Composable
fun VaultWaitDialog(app: AppEntry, onChosen: (Duration?) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.vault_wait_title, app.label)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = stringResource(R.string.vault_wait_explainer, app.label),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                WaitChoice(
                    text = stringResource(R.string.vault_wait_none),
                    selected = app.vaultWait == null,
                    onClick = { onChosen(null) },
                )
                Defaults.VAULT_WAITS.forEach { wait ->
                    WaitChoice(
                        text = stringResource(R.string.vault_wait_at_least, waitText(wait)),
                        selected = app.vaultWait == wait,
                        onClick = { onChosen(wait) },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.swap_cancel)) } },
    )
}
