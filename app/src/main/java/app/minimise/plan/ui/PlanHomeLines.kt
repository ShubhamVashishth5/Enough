package app.minimise.plan.ui

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.minimise.R
import app.minimise.core.time.TimeSource
import app.minimise.core.ui.timeText
import app.minimise.plan.domain.PlanNow
import app.minimise.plan.domain.PlanRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** The plan going on now and the next one within a day; null until loaded. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PlanHomeViewModel @Inject constructor(
    repository: PlanRepository,
    timeSource: TimeSource,
) : ViewModel() {
    val plans: StateFlow<PlanNow?> = minuteTicks(timeSource)
        .flatMapLatest { now -> repository.observeOverlapping(now, now.plusDays(1)).map { PlanNow.at(now, it) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

/**
 * Home's plan: "Now  Gym · until 19:00" and "Next  20:30 Call home", or "Plan your day" when nothing is
 * planned for the next 24 hours. A tap opens the day by the hour.
 *
 * Each line is its own layout child, so home can drop the last one when the app names need the room.
 */
@Composable
fun PlanHomeLines(onOpenPlan: () -> Unit, viewModel: PlanHomeViewModel = hiltViewModel()) {
    val plans by viewModel.plans.collectAsStateWithLifecycle()
    val shown = plans ?: return
    val style = MaterialTheme.typography.titleMedium
    val labels = listOf(stringResource(R.string.plan_home_now), stringResource(R.string.plan_home_next))
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val labelWidth = remember(labels, style, density) {
        with(density) { labels.maxOf { measurer.measure(it, style).size.width }.toDp() } + 12.dp
    }
    val openLabel = stringResource(R.string.a11y_open_plan)
    val now = shown.now
    val next = shown.next
    if (now == null && next == null) {
        Text(
            text = stringResource(R.string.plan_home_empty),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.outline,
            modifier = Modifier
                .padding(top = TOP_GAP)
                .combinedClickable(role = Role.Button, onClickLabel = openLabel, onClick = onOpenPlan)
                .padding(vertical = 6.dp),
        )
        return
    }
    if (now != null) {
        PlanLine(
            label = labels[0],
            text = stringResource(R.string.plan_home_until, now.title, timeText(now.end.toLocalTime())),
            color = MaterialTheme.colorScheme.onSurface,
            labelWidth = labelWidth,
            first = true,
            openLabel = openLabel,
            onClick = onOpenPlan,
        )
    }
    if (next != null) {
        PlanLine(
            label = labels[1],
            text = stringResource(R.string.plan_home_at, timeText(next.start.toLocalTime()), next.title),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            labelWidth = labelWidth,
            first = now == null,
            openLabel = openLabel,
            onClick = onOpenPlan,
        )
    }
}

/** "Now" or "Next" in a column of its own, then the plan, on one line like the tasks above it. */
@Composable
private fun PlanLine(label: String, text: String, color: Color, labelWidth: Dp, first: Boolean, openLabel: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .padding(top = if (first) TOP_GAP else 0.dp)
            .fillMaxWidth()
            .combinedClickable(role = Role.Button, onClickLabel = openLabel, onClick = onClick)
            .semantics(mergeDescendants = true) {}
            .padding(vertical = 6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.outline,
            modifier = Modifier.width(labelWidth),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private val TOP_GAP = 10.dp
