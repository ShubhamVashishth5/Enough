package app.minimise.appwidgets.ui

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.minimise.R
import app.minimise.appwidgets.data.WidgetHostView
import app.minimise.appwidgets.domain.CatalogApp
import app.minimise.appwidgets.domain.CatalogWidget
import app.minimise.appwidgets.domain.GridMetrics
import app.minimise.appwidgets.domain.Placement
import app.minimise.appwidgets.domain.Span
import app.minimise.appwidgets.domain.SpanLimits
import app.minimise.appwidgets.domain.WidgetGrid
import app.minimise.appwidgets.domain.WidgetSizing
import app.minimise.core.ui.AppFilterField
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * The widget sheet: widgets from the user's apps, opened from home's Widgets icon. [startEditing]: it was
 * opened by holding the icon, so it starts ready to resize, move or remove.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WidgetSheet(startEditing: Boolean, onDismiss: () -> Unit, viewModel: WidgetSheetViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = LocalActivity.current

    LaunchedEffect(Unit) { viewModel.onOpened(editing = startEditing) }
    LaunchedEffect(Unit) { viewModel.messages.collect { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() } }

    val bindRequest = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        viewModel.onBindResult(it.resultCode == Activity.RESULT_OK)
    }
    LaunchedEffect(state.request) {
        when (val request = state.request) {
            null -> Unit
            is WidgetRequest.AskToBind -> {
                viewModel.onRequestHandled()
                runCatching { bindRequest.launch(request.intent) }.onFailure { viewModel.onBindResult(false) }
            }
            is WidgetRequest.Configure -> {
                viewModel.onRequestHandled()
                if (activity == null || !viewModel.startConfiguring(activity, request.id)) viewModel.onConfigureFailed(request.id)
            }
        }
    }

    // Widgets update only while their host listens: while the sheet is open and home is in front.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.startListening()
                Lifecycle.Event.ON_STOP -> viewModel.stopListening()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.stopListening()
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            viewModel.onDismissed()
            onDismiss()
        },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        // While editing, a drag resizes a widget rather than pulling the sheet down.
        sheetGesturesEnabled = !state.editing,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth().padding(horizontal = SHEET_PADDING)) {
            val metrics = remember(maxWidth) { gridMetrics(maxWidth) }
            LaunchedEffect(metrics) { viewModel.onGridMeasured(metrics) }
            when (state.page) {
                SheetPage.WIDGETS -> WidgetsPage(
                    state = state,
                    metrics = metrics,
                    createView = viewModel::createView,
                    onAdd = viewModel::onAddTapped,
                    onEditToggled = viewModel::onEditToggled,
                    onLongPress = viewModel::onWidgetLongPressed,
                    onSelect = viewModel::onWidgetSelected,
                    onResize = viewModel::onResize,
                    onMove = viewModel::onMove,
                    onReconfigure = viewModel::onReconfigure,
                    onRemove = viewModel::onRemove,
                )
                SheetPage.ADD -> AddPage(
                    query = state.query,
                    catalog = state.catalog,
                    metrics = metrics,
                    loadPreview = viewModel::preview,
                    onQueryChange = viewModel::onQueryChanged,
                    onPick = viewModel::onWidgetPicked,
                    onBack = viewModel::onBackToWidgets,
                )
            }
        }
    }
}

@Composable
private fun WidgetsPage(
    state: WidgetSheetUiState,
    metrics: GridMetrics,
    createView: (Context, Int) -> WidgetHostView?,
    onAdd: () -> Unit,
    onEditToggled: () -> Unit,
    onLongPress: (Int) -> Unit,
    onSelect: (Int) -> Unit,
    onResize: (Int, Span) -> Unit,
    onMove: (Int, Int) -> Unit,
    onReconfigure: (Int) -> Unit,
    onRemove: (Int) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.widgets_title),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            IconButton(onClick = onAdd) {
                Icon(painterResource(R.drawable.ic_add), contentDescription = stringResource(R.string.widgets_add))
            }
            if (state.widgets.isNotEmpty()) {
                TextButton(onClick = onEditToggled) {
                    Text(stringResource(if (state.editing) R.string.widgets_done else R.string.widgets_edit))
                }
            }
        }

        if (!state.loaded) return@Column
        if (state.widgets.isEmpty()) {
            EmptySheet(hiddenCount = state.hiddenCount, onAdd = onAdd)
            return@Column
        }

        val selected = state.selected.takeIf { state.editing }
        if (selected != null) {
            val index = state.widgets.indexOf(selected)
            val span = WidgetSizing.clamp(selected.placed.span, selected.spec, metrics)
            SelectionBar(
                widget = selected,
                span = span,
                limits = WidgetSizing.limits(selected.spec, metrics),
                canMoveEarlier = index > 0,
                canMoveLater = index < state.widgets.lastIndex,
                onResize = { onResize(selected.id, it) },
                onMove = { onMove(selected.id, it) },
                onReconfigure = { onReconfigure(selected.id) },
                onRemove = { onRemove(selected.id) },
            )
        } else if (state.editing) {
            Text(
                text = stringResource(R.string.widgets_edit_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }

        Column(modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            WidgetGridView(
                widgets = state.widgets,
                metrics = metrics,
                editing = state.editing,
                selectedId = selected?.id,
                createView = createView,
                onLongPress = onLongPress,
                onSelect = onSelect,
                onResize = onResize,
            )
            if (state.hiddenCount > 0) HiddenNote(state.hiddenCount)
        }
    }
}

/** No widgets to show: none added yet, or every one belongs to an app that's in the Vault or Hidden now. */
@Composable
private fun EmptySheet(hiddenCount: Int, onAdd: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
        if (hiddenCount > 0) {
            HiddenNote(hiddenCount)
        } else {
            Text(text = stringResource(R.string.widgets_empty), style = MaterialTheme.typography.bodyLarge)
            Text(
                text = stringResource(R.string.widgets_empty_explainer),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        TextButton(onClick = onAdd, modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.widgets_add)) }
    }
}

/** Says that widgets are kept off the sheet, so a widget whose app went into the Vault doesn't seem lost. */
@Composable
private fun HiddenNote(count: Int) {
    Text(
        text = pluralStringResource(R.plurals.widgets_hidden, count, count),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 8.dp),
    )
}

/** The picked widget's name and size, and every change that can be made to it, as buttons TalkBack reaches too. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SelectionBar(
    widget: SheetWidget,
    span: Span,
    limits: SpanLimits,
    canMoveEarlier: Boolean,
    canMoveLater: Boolean,
    onResize: (Span) -> Unit,
    onMove: (Int) -> Unit,
    onReconfigure: () -> Unit,
    onRemove: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Text(
            text = stringResource(R.string.widgets_selected, widget.label, span.columns, span.rows),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (limits.min.columns != limits.max.columns) {
                BarButton(R.string.widgets_narrower, enabled = span.columns > limits.min.columns) { onResize(span.copy(columns = span.columns - 1)) }
                BarButton(R.string.widgets_wider, enabled = span.columns < limits.max.columns) { onResize(span.copy(columns = span.columns + 1)) }
            }
            if (limits.min.rows != limits.max.rows) {
                BarButton(R.string.widgets_shorter, enabled = span.rows > limits.min.rows) { onResize(span.copy(rows = span.rows - 1)) }
                BarButton(R.string.widgets_taller, enabled = span.rows < limits.max.rows) { onResize(span.copy(rows = span.rows + 1)) }
            }
            BarButton(R.string.widgets_move_earlier, enabled = canMoveEarlier) { onMove(-1) }
            BarButton(R.string.widgets_move_later, enabled = canMoveLater) { onMove(1) }
            if (widget.reconfigurable) BarButton(R.string.widgets_settings, onClick = onReconfigure)
            BarButton(R.string.widgets_remove, onClick = onRemove)
        }
    }
}

@Composable
private fun BarButton(label: Int, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled) { Text(stringResource(label)) }
}

/** The picked widget, its layout place and how far it can be resized. */
private data class Selection(val widget: SheetWidget, val placement: Placement, val limits: SpanLimits)

private enum class Handle { RIGHT, BOTTOM }

/**
 * The widgets on the grid, in order (see [WidgetGrid.pack]). While editing, the picked widget has a handle
 * on its right edge and one on its bottom edge, for each way it can be resized; dragging one resizes it
 * a cell at a time, and the other widgets make room as it goes.
 */
@Composable
private fun WidgetGridView(
    widgets: List<SheetWidget>,
    metrics: GridMetrics,
    editing: Boolean,
    selectedId: Int?,
    createView: (Context, Int) -> WidgetHostView?,
    onLongPress: (Int) -> Unit,
    onSelect: (Int) -> Unit,
    onResize: (Int, Span) -> Unit,
) {
    // The size being dragged to, shown before it's saved.
    var preview by remember { mutableStateOf<Pair<Int, Span>?>(null) }
    var dragging by remember { mutableStateOf(false) }
    val spans = widgets.map { widget ->
        preview?.takeIf { it.first == widget.id }?.second ?: WidgetSizing.clamp(widget.placed.span, widget.spec, metrics)
    }
    val layout = remember(spans, metrics.columns) { WidgetGrid.pack(spans, metrics.columns) }
    val selection = widgets.indexOfFirst { it.id == selectedId }.takeIf { editing && it >= 0 }?.let { index ->
        Selection(widgets[index], layout.placements[index], WidgetSizing.limits(widgets[index].spec, metrics))
    }
    val currentSelection by rememberUpdatedState(selection)
    val currentOnResize by rememberUpdatedState(onResize)
    val haptics = LocalHapticFeedback.current

    // Once a resize is saved the stored size takes over; the preview steps aside even if it never matches.
    LaunchedEffect(preview, dragging, widgets) {
        val shown = preview ?: return@LaunchedEffect
        if (dragging) return@LaunchedEffect
        if (widgets.none { it.id == shown.first && it.placed.span != shown.second }) {
            preview = null
        } else {
            delay(PREVIEW_HOLD_MILLIS)
            preview = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(metrics.cellHeight.dp * layout.rows)
            .pointerInput(metrics) {
                val reach = HANDLE_REACH.toPx()
                val inset = HANDLE_INSET.toPx()
                val cellWidth = metrics.cellWidth.dp.toPx()
                val cellHeight = metrics.cellHeight.dp.toPx()
                val gap = metrics.gap.dp.toPx()
                awaitEachGesture {
                    // The Initial pass: a drag that starts on a handle is the grid's, before any widget sees it.
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val picked = currentSelection ?: return@awaitEachGesture
                    val placement = picked.placement
                    val left = placement.column * cellWidth + gap / 2
                    val top = placement.row * cellHeight + gap / 2
                    val right = left + placement.span.columns * cellWidth - gap
                    val bottom = top + placement.span.rows * cellHeight - gap
                    val handle = handlesFor(picked.limits).firstOrNull { handle ->
                        val center = when (handle) {
                            Handle.RIGHT -> Offset(right - inset, (top + bottom) / 2)
                            Handle.BOTTOM -> Offset((left + right) / 2, bottom - inset)
                        }
                        (center - down.position).getDistance() <= reach
                    } ?: return@awaitEachGesture
                    down.consume()
                    dragging = true
                    val start = placement.span
                    var last = start
                    var total = Offset.Zero
                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            total += change.positionChangeIgnoreConsumed()
                            change.consume()
                            val wanted = when (handle) {
                                Handle.RIGHT -> start.copy(columns = start.columns + (total.x / cellWidth).roundToInt())
                                Handle.BOTTOM -> start.copy(rows = start.rows + (total.y / cellHeight).roundToInt())
                            }
                            val next = Span(
                                wanted.columns.coerceIn(picked.limits.min.columns, picked.limits.max.columns),
                                wanted.rows.coerceIn(picked.limits.min.rows, picked.limits.max.rows),
                            )
                            if (next != last) {
                                last = next
                                preview = picked.widget.id to next
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                    } finally {
                        dragging = false
                    }
                    if (last != start) currentOnResize(picked.widget.id, last)
                }
            },
    ) {
        widgets.forEachIndexed { index, widget ->
            key(widget.id) {
                WidgetCell(
                    widget = widget,
                    placement = layout.placements[index],
                    metrics = metrics,
                    editing = editing,
                    isSelected = widget.id == selectedId,
                    createView = createView,
                    onLongPress = { onLongPress(widget.id) },
                    onSelect = { onSelect(widget.id) },
                )
            }
        }
        selection?.let { ResizeHandles(it, metrics) }
    }
}

private fun handlesFor(limits: SpanLimits): List<Handle> = buildList {
    if (limits.min.columns != limits.max.columns) add(Handle.RIGHT)
    if (limits.min.rows != limits.max.rows) add(Handle.BOTTOM)
}

/** One widget: the app's own view, and while editing, a cover that takes taps to pick it instead. */
@Composable
private fun WidgetCell(
    widget: SheetWidget,
    placement: Placement,
    metrics: GridMetrics,
    editing: Boolean,
    isSelected: Boolean,
    createView: (Context, Int) -> WidgetHostView?,
    onLongPress: () -> Unit,
    onSelect: () -> Unit,
) {
    val width = metrics.widthOf(placement.span)
    val height = metrics.heightOf(placement.span)
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    Box(
        modifier = Modifier
            .offset(x = (placement.column * metrics.cellWidth + metrics.gap / 2).dp, y = (placement.row * metrics.cellHeight + metrics.gap / 2).dp)
            .size(width.dp, height.dp),
    ) {
        AndroidView(
            factory = { context -> createView(context, widget.id) ?: FrameLayout(context) },
            update = { view ->
                if (view is WidgetHostView) {
                    view.onLongPress = { currentOnLongPress() }
                    view.reportSize(width, height)
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (editing) {
            val outline = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clip(CELL_SHAPE)
                    .background(if (isSelected) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f) else Color.Transparent)
                    .border(if (isSelected) 2.dp else 1.dp, outline, CELL_SHAPE)
                    .clickable(role = Role.Button, onClickLabel = stringResource(R.string.a11y_widget_select), onClick = onSelect)
                    .semantics {
                        contentDescription = widget.label
                        selected = isSelected
                    },
            )
        }
    }
}

/** Round handles on the picked widget's right and bottom edges, for the ways it can be resized. */
@Composable
private fun ResizeHandles(selection: Selection, metrics: GridMetrics) {
    val placement = selection.placement
    val left = placement.column * metrics.cellWidth + metrics.gap / 2
    val top = placement.row * metrics.cellHeight + metrics.gap / 2
    val width = metrics.widthOf(placement.span)
    val height = metrics.heightOf(placement.span)
    val inset = HANDLE_INSET.value
    val half = HANDLE_SIZE.value / 2
    handlesFor(selection.limits).forEach { handle ->
        val (x, y) = when (handle) {
            Handle.RIGHT -> (left + width - inset) to (top + height / 2)
            Handle.BOTTOM -> (left + width / 2) to (top + height - inset)
        }
        Box(
            modifier = Modifier
                .offset(x = (x - half).dp, y = (y - half).dp)
                .size(HANDLE_SIZE)
                .background(MaterialTheme.colorScheme.onSurface, CircleShape)
                .border(2.dp, MaterialTheme.colorScheme.surfaceContainer, CircleShape),
        )
    }
}

/** Every widget the user's apps offer, grouped by app, with a search box. Picking one adds it. */
@Composable
private fun AddPage(
    query: String,
    catalog: List<CatalogApp>?,
    metrics: GridMetrics,
    loadPreview: suspend (String, Int) -> Bitmap?,
    onQueryChange: (String) -> Unit,
    onPick: (String) -> Unit,
    onBack: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onBack) {
                Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.a11y_widgets_back))
            }
            Text(
                text = stringResource(R.string.widgets_add),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() },
            )
        }
        AppFilterField(
            query = query,
            onQueryChange = onQueryChange,
            hint = stringResource(R.string.widgets_search_hint),
            modifier = Modifier.padding(vertical = 8.dp),
        )
        when {
            catalog == null -> Note(stringResource(R.string.widgets_loading))
            catalog.isEmpty() -> Note(stringResource(if (query.isBlank()) R.string.widgets_none_installed else R.string.widgets_none_match))
            else -> LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                catalog.forEach { app ->
                    item(key = "app:" + app.packageName) {
                        Text(
                            text = app.label,
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.padding(top = 16.dp, bottom = 4.dp).semantics { heading() },
                        )
                    }
                    items(app.widgets, key = { it.provider }) { widget ->
                        WidgetChoice(widget, WidgetSizing.defaultSpan(widget.spec, metrics), loadPreview, onPick = { onPick(widget.provider) })
                    }
                }
                item(key = "vault-note") { Note(stringResource(R.string.widgets_vault_note)) }
            }
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 16.dp),
    )
}

@Composable
private fun WidgetChoice(widget: CatalogWidget, span: Span, loadPreview: suspend (String, Int) -> Bitmap?, onPick: () -> Unit) {
    val spoken = widget.label + ", " + stringResource(R.string.a11y_widget_size, span.columns, span.rows)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onPick)
            .semantics(mergeDescendants = true) { contentDescription = spoken }
            .padding(vertical = 8.dp),
    ) {
        WidgetPreview(widget.provider, loadPreview)
        Column(modifier = Modifier.weight(1f)) {
            Text(text = widget.label, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                text = stringResource(R.string.widgets_size, span.columns, span.rows),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            widget.description?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The widget's preview picture from its app, or else its app's icon. */
@Composable
private fun WidgetPreview(provider: String, loadPreview: suspend (String, Int) -> Bitmap?) {
    val maxPx = with(LocalDensity.current) { PREVIEW_SIZE.roundToPx() }
    val bitmap by produceState<ImageBitmap?>(null, provider, maxPx) { value = loadPreview(provider, maxPx)?.asImageBitmap() }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(PREVIEW_SIZE)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        bitmap?.let {
            Image(bitmap = it, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(6.dp))
        }
    }
}

/**
 * Four columns on a phone, more on a wider screen, so a widget made for a four-column home screen
 * looks as its app meant. Cells are about square, within limits on very narrow or wide screens.
 */
private fun gridMetrics(width: Dp): GridMetrics {
    val columns = (width / MIN_CELL_WIDTH).toInt().coerceIn(MIN_COLUMNS, MAX_COLUMNS)
    val cellWidth = width.value / columns
    return GridMetrics(columns = columns, cellWidth = cellWidth, cellHeight = cellWidth.coerceIn(MIN_CELL_HEIGHT, MAX_CELL_HEIGHT))
}

private val SHEET_PADDING = 16.dp
private val MIN_CELL_WIDTH = 80.dp
private const val MIN_COLUMNS = 4
private const val MAX_COLUMNS = 8
private const val MIN_CELL_HEIGHT = 72f
private const val MAX_CELL_HEIGHT = 100f
private val CELL_SHAPE = RoundedCornerShape(16.dp)
private val HANDLE_SIZE = 20.dp

/** How far inside the widget's edge a handle sits, so a widget at the sheet's edge still has a whole handle. */
private val HANDLE_INSET = 10.dp

/** How close to a handle a drag must start: a fingertip, not the dot. */
private val HANDLE_REACH = 28.dp
private val PREVIEW_SIZE = 88.dp
private const val PREVIEW_HOLD_MILLIS = 600L
