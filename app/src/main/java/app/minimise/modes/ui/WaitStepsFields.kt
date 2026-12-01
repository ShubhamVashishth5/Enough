package app.minimise.modes.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.minimise.R
import app.minimise.core.ui.waitText
import app.minimise.modes.domain.WaitSteps
import kotlin.time.Duration

/**
 * The Vault pause, a row per step with − and + through [app.minimise.core.Defaults.VAULT_WAITS]. Each
 * step is set on its own, in any order.
 */
@Composable
fun WaitStepsFields(steps: List<Duration>, onStep: (index: Int, longer: Boolean) -> Unit, modifier: Modifier = Modifier) {
    val labels = stringArrayResource(R.array.wait_step_labels)
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        steps.forEachIndexed { index, wait ->
            val label = labels.getOrElse(index) { labels.last() }
            val shorter = stringResource(R.string.a11y_wait_shorter, label)
            val longer = stringResource(R.string.a11y_wait_longer, label)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(text = label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                OutlinedButton(
                    onClick = { onStep(index, false) },
                    enabled = WaitSteps.shorter(wait) != null,
                    modifier = Modifier.semantics { contentDescription = shorter },
                ) { Text("−") }
                Text(
                    text = waitText(wait),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.width(96.dp).padding(horizontal = 4.dp),
                )
                OutlinedButton(
                    onClick = { onStep(index, true) },
                    enabled = WaitSteps.longer(wait) != null,
                    modifier = Modifier.semantics { contentDescription = longer },
                ) { Text("+") }
            }
        }
    }
}
