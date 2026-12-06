package app.minimise.plan.ui

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.minimise.R
import app.minimise.core.ui.ScreenScaffold
import app.minimise.core.ui.durationText
import app.minimise.core.ui.timeText
import app.minimise.plan.domain.Plan
import app.minimise.plan.domain.PlanLanes
import app.minimise.plan.domain.PlanRow
import app.minimise.plan.domain.PlanRows
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.time.toKotlinDuration
import kotlinx.coroutines.flow.first

@Composable
fun PlanRoute(viewModel: PlanViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    PlanScreen(
        state = state,
        onPreviousDay = viewModel::onPreviousDay,
        onNextDay = viewModel::onNextDay,
        onToday = viewModel::onToday,
        onAddAt = viewModel::onAddAt,
        onFreeTapped = viewModel::onFreeTapped,
        onPlanTapped = viewModel::onPlanTapped,
        onPlanHeld = viewModel::onAddAlongside,
    )
    state.draft?.let { draft ->
        PlanDialog(
            draft = draft,
            onTitleChange = viewModel::onTitleChange,
            onStartPicked = viewModel::onStartPicked,
            onStartNudged = viewModel::onStartNudged,
            onLengthPicked = viewModel::onLengthPicked,
            onEndPicked = viewModel::onEndPicked,
            onSave = viewModel::onSave,
            onDelete = viewModel::onDelete,
            onAddAlongside = viewModel::onAddAlongsideDraft,
            onDismiss = viewModel::onDismissDraft,
        )
    }
}

/**
 * One day, from when it starts to the same time the next morning, on one screen: plans drawn to scale,
 * and each stretch with nothing planned folded into one short row. The hours scale so the day fits; a
 * day too full for that scrolls, and opens at the current time.
 */
@Composable
fun PlanScreen(
    state: PlanUiState,
    onPreviousDay: () -> Unit,
    onNextDay: () -> Unit,
    onToday: () -> Unit,
    onAddAt: (LocalDateTime) -> Unit,
    onFreeTapped: (PlanRow.Free) -> Unit,
    onPlanTapped: (Plan) -> Unit,
    /** A long press: plan something else at the same time. */
    onPlanHeld: (Plan) -> Unit = {},
) {
    ScreenScaffold(title = stringResource(R.string.plan_title)) {
        val day = state.day ?: return@ScreenScaffold
        val rows = state.rows
        DayHeader(day = day.date, today = state.today, onPrevious = onPreviousDay, onNext = onNextDay, onToday = onToday)
        if (rows.none { it is PlanRow.Busy }) {
            Text(
                text = stringResource(R.string.plan_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
        val labelWidth = labelWidth(rows)
        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val perHour = hourHeight(rows, viewport = maxHeight)
            val heights = rows.map { rowHeight(it, perHour) }
            val scroll = rememberScrollState()
            val density = LocalDensity.current
            val viewport = maxHeight
            LaunchedEffect(day) {
                val now = state.now ?: return@LaunchedEffect
                val index = rows.indexOfFirst { it.contains(now) }
                if (index < 0 || heights.fold(0.dp) { sum, it -> sum + it } <= viewport) return@LaunchedEffect
                // Wait for the first layout, which tells how far the day can scroll.
                snapshotFlow { scroll.maxValue }.first { it != Int.MAX_VALUE }
                val top = heights.take(index).fold(0.dp) { sum, it -> sum + it } - SCROLL_LEAD
                scroll.scrollTo(with(density) { top.coerceAtLeast(0.dp).roundToPx() })
            }
            Column(modifier = Modifier.fillMaxSize().verticalScroll(scroll)) {
                rows.forEachIndexed { index, row ->
                    when (row) {
                        is PlanRow.Free -> FreeRow(
                            row = row,
                            wholeDay = rows.size == 1,
                            nowHere = state.now?.let(row::contains) == true,
                            labelWidth = labelWidth,
                            onClick = { onFreeTapped(row) },
                        )
                        is PlanRow.Busy -> BusyRow(
                            row = row,
                            height = heights[index],
                            perMinute = perHour / 60f,
                            labelWidth = labelWidth,
                            now = state.now,
                            onAddAt = onAddAt,
                            onPlanTapped = onPlanTapped,
                            onPlanHeld = onPlanHeld,
                        )
                    }
                }
            }
        }
    }
}

/** "Today · Sat 6 Dec", with arrows to the day before and after. A tap on another day's name comes back to today. */
@Composable
private fun DayHeader(day: LocalDate, today: LocalDate?, onPrevious: () -> Unit, onNext: () -> Unit, onToday: () -> Unit) {
    val date = remember(day) {
        val locale = Locale.getDefault()
        day.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEdMMM"), locale))
    }
    val name = when (today) {
        day -> stringResource(R.string.plan_today, date)
        day.minusDays(1) -> stringResource(R.string.plan_tomorrow, date)
        day.plusDays(1) -> stringResource(R.string.plan_yesterday, date)
        else -> date
    }
    val isToday = today == day
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
            text = name,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier
                .weight(1f)
                .clickable(enabled = !isToday, role = Role.Button, onClickLabel = stringResource(R.string.a11y_plan_go_today), onClick = onToday)
                .padding(vertical = 8.dp),
        )
        IconButton(onClick = onPrevious) {
            Icon(painter = painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.a11y_plan_previous_day))
        }
        IconButton(onClick = onNext, modifier = Modifier.offset(x = 12.dp)) {
            Icon(
                painter = painterResource(R.drawable.ic_arrow_back),
                contentDescription = stringResource(R.string.a11y_plan_next_day),
                modifier = Modifier.rotate(180f),
            )
        }
    }
}

/** "3 h free", and the time it starts. A tap plans something in it. */
@Composable
private fun FreeRow(row: PlanRow.Free, wholeDay: Boolean, nowHere: Boolean, labelWidth: Dp, onClick: () -> Unit) {
    val length = durationText(Duration.between(row.from, row.until).toKotlinDuration())
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(FREE_HEIGHT)
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.a11y_plan_here), onClick = onClick),
    ) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(start = labelWidth))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxSize()) {
            // A day with nothing planned needs no time beside it.
            if (wholeDay) Spacer(modifier = Modifier.width(labelWidth)) else TimeLabel(row.from, labelWidth)
            if (nowHere) {
                NowDot()
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = if (wholeDay) stringResource(R.string.plan_nothing) else stringResource(R.string.plan_free, length),
                style = MaterialTheme.typography.bodyMedium,
                color = if (nowHere) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.outline,
            )
        }
    }
}

/**
 * Plans close together, to scale, with the full hours inside marked. They sit side by side where they
 * overlap, and one too short to read is drawn [MIN_BLOCK] tall. A tap on the space between them plans
 * something at that time; holding a plan plans something else beside it.
 */
@Composable
private fun BusyRow(
    row: PlanRow.Busy,
    height: Dp,
    perMinute: Dp,
    labelWidth: Dp,
    now: LocalDateTime?,
    onAddAt: (LocalDateTime) -> Unit,
    onPlanTapped: (Plan) -> Unit,
    onPlanHeld: (Plan) -> Unit,
) {
    val addLabel = stringResource(R.string.a11y_plan_at, timeText(row.from.toLocalTime()))
    val lanes = remember(row) { PlanLanes.of(row.plans) }
    BoxWithConstraints(modifier = Modifier.fillMaxWidth().height(height)) {
        val areaWidth = maxWidth - labelWidth
        HourMark(time = row.from, labelWidth = labelWidth, line = MaterialTheme.colorScheme.outlineVariant)
        // An hour too close to the time above it keeps its line but not its label.
        var labelled = row.from
        fullHoursIn(row).forEach { hour ->
            val roomy = perMinute * minutes(labelled, hour).toFloat() >= LABEL_ROOM
            if (roomy) labelled = hour
            HourMark(
                time = hour,
                labelWidth = labelWidth,
                line = MaterialTheme.colorScheme.surfaceContainerHigh,
                showLabel = roomy,
                modifier = Modifier.offset(y = perMinute * minutes(row.from, hour).toFloat()),
            )
        }
        Box(
            modifier = Modifier
                .padding(start = labelWidth)
                .fillMaxSize()
                .pointerInput(row, perMinute) {
                    detectTapGestures { offset -> onAddAt(PlanRows.timeIn(row, (offset.y / perMinute.toPx()).toLong())) }
                }
                .semantics {
                    contentDescription = addLabel
                    onClick { onAddAt(row.from); true }
                },
        )
        row.plans.forEachIndexed { index, plan ->
            val lane = lanes[index]
            val start = maxOf(plan.start, row.from)
            val end = minOf(plan.end, row.until)
            val blockHeight = maxOf(perMinute * minutes(start, end).toFloat(), MIN_BLOCK)
            val top = minOf(perMinute * minutes(row.from, start).toFloat(), height - blockHeight)
            val width = areaWidth / lane.count
            PlanBlock(
                plan = plan,
                past = now != null && plan.end <= now,
                underWay = now != null && plan.isOnAt(now),
                compact = blockHeight < ROOMY_HEIGHT,
                onClick = { onPlanTapped(plan) },
                onLongClick = { onPlanHeld(plan) },
                modifier = Modifier
                    .offset(x = labelWidth + width * lane.index, y = top)
                    .size(width = width, height = blockHeight)
                    .padding(start = 2.dp, top = 1.dp, bottom = 1.dp),
            )
        }
        if (now != null && row.contains(now)) {
            NowLine(modifier = Modifier.offset(y = perMinute * minutes(row.from, now).toFloat() - NOW_DOT / 2).padding(start = labelWidth - NOW_DOT / 2))
        }
    }
}

/** A time at the left, and a line across from it. */
@Composable
private fun HourMark(time: LocalDateTime, labelWidth: Dp, line: Color, modifier: Modifier = Modifier, showLabel: Boolean = true) {
    Row(modifier = modifier.fillMaxWidth()) {
        if (showLabel) TimeLabel(time, labelWidth, modifier = Modifier.padding(top = 2.dp)) else Spacer(modifier = Modifier.width(labelWidth))
        HorizontalDivider(color = line, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun TimeLabel(time: LocalDateTime, width: Dp, modifier: Modifier = Modifier) {
    Text(
        text = timeText(time.toLocalTime()),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.outline,
        modifier = modifier.width(width),
    )
}

/** A plan: its title and times. The one under way is outlined; past ones are dimmed. */
@Composable
private fun PlanBlock(
    plan: Plan,
    past: Boolean,
    underWay: Boolean,
    compact: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier,
) {
    val shape = RoundedCornerShape(6.dp)
    val range = stringResource(R.string.plan_range, timeText(plan.start.toLocalTime()), timeText(plan.end.toLocalTime()))
    val titleColor = if (past) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
    Column(
        verticalArrangement = if (compact) Arrangement.Center else Arrangement.Top,
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .then(if (underWay) Modifier.border(1.dp, MaterialTheme.colorScheme.onSurface, shape) else Modifier)
            .combinedClickable(
                role = Role.Button,
                onClickLabel = stringResource(R.string.a11y_plan_change),
                onClick = onClick,
                onLongClickLabel = stringResource(R.string.a11y_plan_add_alongside),
                onLongClick = onLongClick,
            )
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 8.dp, vertical = if (compact) 0.dp else 4.dp),
    ) {
        if (compact) {
            // The title first: the times get whatever room it leaves.
            Row {
                Text(
                    text = plan.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = titleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "  $range",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.outline,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
        } else {
            Text(
                text = plan.title,
                style = MaterialTheme.typography.bodyMedium,
                color = titleColor,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = range,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
                maxLines = 1,
            )
        }
    }
}

/** Where the day is now: a dot on the time line and a rule across the plans. */
@Composable
private fun NowLine(modifier: Modifier) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier.fillMaxWidth()) {
        NowDot()
        Box(modifier = Modifier.weight(1f).height(1.5.dp).background(MaterialTheme.colorScheme.onSurface))
    }
}

@Composable
private fun NowDot() {
    Box(modifier = Modifier.size(NOW_DOT).clip(CircleShape).background(MaterialTheme.colorScheme.onSurface))
}

/** Wide enough for the longest time the day shows, and a gap. */
@Composable
private fun labelWidth(rows: List<PlanRow>): Dp {
    val labels = rows.flatMap { row -> listOf(row.from) + if (row is PlanRow.Busy) fullHoursIn(row) else emptyList() }
        .map { timeText(it.toLocalTime()) }
    val style = MaterialTheme.typography.labelMedium
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(labels, style, density) {
        with(density) { (labels.maxOfOrNull { measurer.measure(it, style).size.width } ?: 0).toDp() } + LABEL_GAP
    }
}

/**
 * How tall an hour of plans is: what's left of the screen once the free rows have theirs, shared among
 * the planned hours, between [MIN_HOUR] and [MAX_HOUR].
 */
private fun hourHeight(rows: List<PlanRow>, viewport: Dp): Dp {
    val busyMinutes = rows.filterIsInstance<PlanRow.Busy>().sumOf { it.minutes }
    if (busyMinutes == 0L) return MAX_HOUR
    val spare = viewport - FREE_HEIGHT * rows.count { it is PlanRow.Free }
    return (spare * (60f / busyMinutes)).coerceIn(MIN_HOUR, MAX_HOUR)
}

private fun rowHeight(row: PlanRow, perHour: Dp): Dp = when (row) {
    is PlanRow.Free -> FREE_HEIGHT
    is PlanRow.Busy -> maxOf(perHour * (row.minutes / 60f), MIN_BLOCK)
}

/** The full hours strictly inside [row], each marked on it. */
private fun fullHoursIn(row: PlanRow.Busy): List<LocalDateTime> =
    generateSequence(row.from.truncatedTo(ChronoUnit.HOURS).plusHours(1)) { it.plusHours(1) }.takeWhile { it < row.until }.toList()

private fun minutes(from: LocalDateTime, until: LocalDateTime): Long = Duration.between(from, until).toMinutes()

private val FREE_HEIGHT = 40.dp
private val MIN_HOUR = 40.dp
private val MAX_HOUR = 80.dp

/** Shorter plans are drawn this tall, so their title can be read and tapped. */
private val MIN_BLOCK = 28.dp

/** From this tall, a plan has room for its times under its title. */
private val ROOMY_HEIGHT = 46.dp

private val LABEL_GAP = 12.dp

/** The least space between two times down the left, so neither runs into the other. */
private val LABEL_ROOM = 22.dp
private val NOW_DOT = 8.dp

/** How much shows above the current time when a long day opens scrolled to it. */
private val SCROLL_LEAD = 16.dp
