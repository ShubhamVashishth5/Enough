package app.minimise.unlock.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.minimise.R
import app.minimise.core.ui.ScreenScaffold
import app.minimise.core.ui.dateTimeText
import app.minimise.core.ui.durationText
import app.minimise.unlock.domain.Totp
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeEncoder

/** @param onApplyNow opens Apply now for a new pairing still waiting, to start it with a code from the old one. */
@Composable
fun FriendKeyRoute(onApplyNow: (Long) -> Unit, viewModel: FriendKeyViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val account = stringResource(R.string.friend_key_account)
    val shareTitle = stringResource(R.string.friend_key_share_title)
    val copied = stringResource(R.string.friend_key_copied)
    // The setup key must not end up in a screenshot or the recents preview.
    val activity = LocalActivity.current
    DisposableEffect(activity) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    FriendKeyScreen(
        state = state,
        onSetUp = { viewModel.onSetUp(account) },
        onCopy = { secret ->
            copySecret(context, secret, copied)
            viewModel.onShared()
        },
        onSend = { secret ->
            val send = Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, context.getString(R.string.friend_key_share_text, secret))
            runCatching { context.startActivity(Intent.createChooser(send, shareTitle)) }
            viewModel.onShared()
        },
        onConfirm = viewModel::onConfirm,
        onCancelSetup = viewModel::onCancelSetup,
        onDone = viewModel::onDone,
        onApplyNow = onApplyNow,
        onRemove = viewModel::onRemove,
        onRemoveConfirmed = viewModel::onRemoveConfirmed,
        onRemoveDismissed = viewModel::onRemoveDismissed,
    )
}

/** Marked sensitive, so Android doesn't show the key in its clipboard preview. */
private fun copySecret(context: Context, secret: String, copied: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    val clip = ClipData.newPlainText(copied, secret).apply {
        description.extras = PersistableBundle().apply { putBoolean(EXTRA_IS_SENSITIVE, true) }
    }
    clipboard.setPrimaryClip(clip)
    // Android 13 and later say so themselves.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) Toast.makeText(context, copied, Toast.LENGTH_SHORT).show()
}

/** ClipDescription.EXTRA_IS_SENSITIVE, which older phones read too. */
private const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"

@Composable
fun FriendKeyScreen(
    state: FriendKeyUiState,
    onSetUp: () -> Unit,
    onCopy: (String) -> Unit,
    onSend: (String) -> Unit,
    onConfirm: (String) -> Unit,
    onCancelSetup: () -> Unit,
    onDone: () -> Unit,
    onApplyNow: (Long) -> Unit,
    onRemove: () -> Unit,
    onRemoveConfirmed: () -> Unit,
    onRemoveDismissed: () -> Unit,
) {
    ScreenScaffold(title = stringResource(R.string.friend_key_title)) {
        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
            val setup = state.setup
            val result = state.result
            when {
                setup != null -> Setup(setup, onCopy, onSend, onConfirm, onCancelSetup)
                result != null -> Result(result, onApplyNow, onDone)
                else -> Overview(state, onSetUp, onApplyNow, onRemove)
            }
        }
    }
    if (state.confirmingRemoval) {
        AlertDialog(
            onDismissRequest = onRemoveDismissed,
            title = { Text(stringResource(R.string.friend_key_remove)) },
            text = { Text(stringResource(R.string.friend_key_remove_body)) },
            confirmButton = { TextButton(onClick = onRemoveConfirmed) { Text(stringResource(R.string.key_remove)) } },
            dismissButton = { TextButton(onClick = onRemoveDismissed) { Text(stringResource(R.string.swap_cancel)) } },
        )
    }
}

@Composable
private fun Overview(state: FriendKeyUiState, onSetUp: () -> Unit, onApplyNow: (Long) -> Unit, onRemove: () -> Unit) {
    Muted(stringResource(R.string.friend_key_explainer))
    Text(
        text = when {
            state.paired -> stringResource(R.string.friend_key_paired)
            state.codesLeft > 0 -> pluralStringResource(R.plurals.friend_key_codes_left, state.codesLeft, state.codesLeft)
            else -> stringResource(R.string.friend_key_none)
        },
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(top = 16.dp),
    )
    val waitingId = state.waitingId
    if (waitingId != null) {
        Text(
            text = stringResource(R.string.friend_key_waiting, durationText(state.waitingFor ?: kotlin.time.Duration.ZERO)),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(top = 8.dp),
        )
        if (state.paired || state.codesLeft > 0) {
            TextButton(onClick = { onApplyNow(waitingId) }) { Text(stringResource(R.string.friend_key_start_now)) }
        }
    }
    OutlinedButton(onClick = onSetUp, modifier = Modifier.padding(top = 16.dp)) {
        Text(stringResource(if (state.paired || waitingId != null) R.string.friend_key_pair_new else R.string.friend_key_set_up))
    }
    if (state.paired || state.codesLeft > 0) {
        TextButton(onClick = onRemove) { Text(stringResource(R.string.friend_key_remove)) }
    }
}

@Composable
private fun Setup(
    setup: FriendKeySetup,
    onCopy: (String) -> Unit,
    onSend: (String) -> Unit,
    onConfirm: (String) -> Unit,
    onCancel: () -> Unit,
) {
    val bitmap = remember(setup.uri) { BarcodeEncoder().encodeBitmap(setup.uri, BarcodeFormat.QR_CODE, QR_SIZE, QR_SIZE) }
    Muted(stringResource(R.string.friend_key_scan))
    Image(
        bitmap = bitmap.asImageBitmap(),
        contentDescription = stringResource(R.string.friend_key_qr_description),
        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
    )
    Muted(stringResource(R.string.friend_key_or_type))
    Text(
        text = Totp.grouped(setup.secret),
        style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Monospace),
        modifier = Modifier.padding(vertical = 8.dp),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { onCopy(setup.secret) }) { Text(stringResource(R.string.friend_key_copy)) }
        OutlinedButton(onClick = { onSend(setup.secret) }) { Text(stringResource(R.string.friend_key_send)) }
    }
    Muted(stringResource(R.string.friend_key_never_expires), Modifier.padding(top = 8.dp))

    var code by rememberSaveable { mutableStateOf("") }
    Text(
        text = stringResource(R.string.friend_key_confirm_ask),
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.padding(top = 24.dp),
    )
    OutlinedTextField(
        value = code,
        onValueChange = { code = it.take(CODE_FIELD_LENGTH) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
    if (setup.wrongCode) Muted(stringResource(R.string.friend_key_confirm_wrong))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
        OutlinedButton(onClick = { onConfirm(code) }) { Text(stringResource(R.string.friend_code_check)) }
        TextButton(onClick = onCancel) { Text(stringResource(R.string.swap_cancel)) }
    }
}

@Composable
private fun Result(result: FriendKeyResult, onApplyNow: (Long) -> Unit, onDone: () -> Unit) {
    when (result) {
        is FriendKeyResult.Waiting -> {
            Text(stringResource(R.string.friend_key_set_up_done), style = MaterialTheme.typography.titleMedium)
            if (result.shared) Muted(stringResource(R.string.friend_key_delete_message), Modifier.padding(top = 8.dp))
            if (result.canSkip) {
                TextButton(onClick = { onApplyNow(result.pendingId) }) { Text(stringResource(R.string.friend_key_start_now)) }
            }
        }
        is FriendKeyResult.Locked -> Text(
            text = result.until?.let { stringResource(R.string.lock_refused, dateTimeText(it)) }
                ?: stringResource(R.string.lock_refused_short),
            style = MaterialTheme.typography.bodyLarge,
        )
    }
    OutlinedButton(onClick = onDone, modifier = Modifier.padding(top = 16.dp)) { Text(stringResource(R.string.friend_key_done)) }
}

@Composable
private fun Muted(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

private const val QR_SIZE = 768

/** Room for a code typed with spaces. */
private const val CODE_FIELD_LENGTH = 9
