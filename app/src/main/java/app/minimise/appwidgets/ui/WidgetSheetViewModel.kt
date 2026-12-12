package app.minimise.appwidgets.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.minimise.R
import app.minimise.apps.domain.AppRepository
import app.minimise.appwidgets.data.AppWidgets
import app.minimise.appwidgets.data.WidgetHostView
import app.minimise.appwidgets.data.WidgetStore
import app.minimise.appwidgets.domain.CatalogApp
import app.minimise.appwidgets.domain.CatalogWidget
import app.minimise.appwidgets.domain.GridMetrics
import app.minimise.appwidgets.domain.PlacedWidget
import app.minimise.appwidgets.domain.SizeSpec
import app.minimise.appwidgets.domain.Span
import app.minimise.appwidgets.domain.WidgetCatalog
import app.minimise.appwidgets.domain.WidgetList
import app.minimise.appwidgets.domain.WidgetRules
import app.minimise.appwidgets.domain.WidgetSizing
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class SheetPage { WIDGETS, ADD }

/** A widget on the sheet, with what its app says about it. */
data class SheetWidget(val placed: PlacedWidget, val label: String, val spec: SizeSpec, val reconfigurable: Boolean) {
    val id: Int get() = placed.id
}

/** A step of adding a widget that needs the activity: Android's question, or the widget's settings screen. */
sealed interface WidgetRequest {
    data class AskToBind(val intent: Intent) : WidgetRequest

    data class Configure(val id: Int) : WidgetRequest
}

data class WidgetSheetUiState(
    val loaded: Boolean = false,
    val widgets: List<SheetWidget> = emptyList(),
    /** Widgets kept off the sheet while their apps are in the Vault or Hidden. */
    val hiddenCount: Int = 0,
    /** Editing: widgets don't take taps, and one can be picked to resize, move or remove. */
    val editing: Boolean = false,
    val selectedId: Int? = null,
    val page: SheetPage = SheetPage.WIDGETS,
    val query: String = "",
    /** The picker's list; null while it's being read. */
    val catalog: List<CatalogApp>? = null,
    /** Something the sheet must open, then report back on. */
    val request: WidgetRequest? = null,
) {
    val selected: SheetWidget? get() = widgets.firstOrNull { it.id == selectedId }
}

/**
 * The widget sheet. Adding a widget goes: pick it, then Android's "Allow Enough to create widgets?" if the
 * user hasn't said always, then the widget's own settings screen if it has one, then onto the sheet.
 * Giving up at any step frees the widget id. None of this is a rule: changes apply at once.
 */
@HiltViewModel
class WidgetSheetViewModel @Inject constructor(
    private val appWidgets: AppWidgets,
    private val store: WidgetStore,
    appRepository: AppRepository,
) : ViewModel() {
    private val kinds = appRepository.apps.map { apps -> apps.associate { it.packageName to it.kind } }.distinctUntilChanged()

    private data class Local(
        val editing: Boolean = false,
        val selectedId: Int? = null,
        val page: SheetPage = SheetPage.WIDGETS,
        val query: String = "",
        val request: WidgetRequest? = null,
    )

    private val local = MutableStateFlow(Local())
    private val catalog = MutableStateFlow<List<CatalogWidget>?>(null)

    /** The widget being added, from picking it until it's on the sheet or given up. */
    private data class Adding(val id: Int, val provider: String, val span: Span, val options: Bundle)

    private var adding: Adding? = null

    /** The sheet's grid as last measured: new widgets are sized for it. */
    private var grid: GridMetrics? = null

    private val messageEvents = MutableSharedFlow<Int>(extraBufferCapacity = 2)

    /** Short notes for a toast, as string resources. */
    val messages: SharedFlow<Int> = messageEvents.asSharedFlow()

    /** The widgets to show, and how many are kept off the sheet while their apps are in the Vault or Hidden. */
    private val shown = combine(store.widgets, kinds) { placed, kinds ->
        val allowed = WidgetRules.shown(placed, kinds)
        // Android's details for each widget: a widget it no longer knows (its app removed) is left out until pruned.
        val widgets = allowed.mapNotNull { widget ->
            appWidgets.info(widget.id)?.let { info ->
                SheetWidget(widget, appWidgets.label(info), appWidgets.spec(info), appWidgets.reconfigurable(info))
            }
        }
        widgets to placed.size - allowed.size
    }.flowOn(Dispatchers.IO)

    val uiState: StateFlow<WidgetSheetUiState> = combine(shown, kinds, local, catalog) { (widgets, hidden), kinds, local, catalog ->
        WidgetSheetUiState(
            loaded = true,
            widgets = widgets,
            hiddenCount = hidden,
            editing = local.editing && widgets.isNotEmpty(),
            selectedId = local.selectedId?.takeIf { id -> widgets.any { it.id == id } },
            page = local.page,
            query = local.query,
            catalog = catalog?.let { WidgetCatalog.group(it, kinds, local.query) },
            request = local.request,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WidgetSheetUiState())

    init {
        viewModelScope.launch {
            appWidgets.configured.collect { result ->
                val pending = adding
                if (pending != null && pending.id == result.id) {
                    if (result.ok) place(pending) else giveUp(pending, failed = false)
                }
            }
        }
        viewModelScope.launch { appWidgets.removed.collect { id -> store.update { WidgetList.remove(it, setOf(id)) } } }
        viewModelScope.launch { appWidgets.providersChanged.collect { if (local.value.page == SheetPage.ADD) loadCatalog() } }
    }

    /**
     * Each time the sheet opens, and again after the activity is recreated. [editing]: opened by holding
     * its icon. A widget still being added is left alone: its settings screen may be about to answer.
     */
    fun onOpened(editing: Boolean) {
        local.value = Local(editing = editing)
        viewModelScope.launch { prune() }
    }

    fun onDismissed() {
        local.update { it.copy(editing = false, selectedId = null, page = SheetPage.WIDGETS, query = "") }
    }

    fun onGridMeasured(metrics: GridMetrics) {
        grid = metrics
    }

    fun startListening() = appWidgets.startListening()

    fun stopListening() = appWidgets.stopListening()

    fun createView(context: Context, id: Int): WidgetHostView? = appWidgets.createView(context, id)

    suspend fun preview(provider: String, maxPx: Int): Bitmap? = appWidgets.preview(provider, maxPx)

    // Editing

    fun onEditToggled() {
        local.update { it.copy(editing = !it.editing, selectedId = null) }
    }

    /** Holding a widget: start editing, with that widget picked. */
    fun onWidgetLongPressed(id: Int) {
        local.update { it.copy(editing = true, selectedId = id) }
    }

    fun onWidgetSelected(id: Int) {
        local.update { it.copy(selectedId = if (it.selectedId == id) null else id) }
    }

    fun onResize(id: Int, span: Span) {
        val widget = uiState.value.widgets.firstOrNull { it.id == id } ?: return
        val fitted = grid?.let { WidgetSizing.clamp(span, widget.spec, it) } ?: span
        viewModelScope.launch { store.update { WidgetList.resize(it, id, fitted) } }
    }

    fun onMove(id: Int, by: Int) {
        // Moves among the widgets shown: a widget hidden while its app is in the Vault keeps its place.
        val shownIds = uiState.value.widgets.map { it.id }
        val from = shownIds.indexOf(id)
        val neighbour = shownIds.getOrNull(from + by) ?: return
        viewModelScope.launch {
            store.update { widgets ->
                val target = widgets.indexOfFirst { it.id == neighbour }
                val current = widgets.indexOfFirst { it.id == id }
                if (target < 0 || current < 0) widgets else WidgetList.move(widgets, id, target - current)
            }
        }
    }

    fun onRemove(id: Int) {
        local.update { it.copy(selectedId = null) }
        viewModelScope.launch {
            store.update { WidgetList.remove(it, setOf(id)) }
            appWidgets.delete(id)
        }
    }

    fun onReconfigure(id: Int) {
        local.update { it.copy(request = WidgetRequest.Configure(id)) }
    }

    // Adding

    fun onAddTapped() {
        local.update { it.copy(page = SheetPage.ADD, query = "", editing = false, selectedId = null) }
        loadCatalog()
    }

    fun onBackToWidgets() {
        local.update { it.copy(page = SheetPage.WIDGETS, query = "") }
    }

    fun onQueryChanged(query: String) {
        local.update { it.copy(query = query) }
    }

    fun onWidgetPicked(provider: String) {
        val grid = grid ?: return
        val info = appWidgets.provider(provider) ?: return fail()
        val span = WidgetSizing.defaultSpan(appWidgets.spec(info), grid)
        val options = AppWidgets.sizeOptions(grid.widthOf(span), grid.heightOf(span))
        val id = appWidgets.allocate() ?: return fail()
        val pending = Adding(id, provider, span, options)
        adding = pending
        if (appWidgets.bind(id, info, options)) {
            afterBind(pending)
        } else {
            local.update { it.copy(request = WidgetRequest.AskToBind(appWidgets.bindIntent(id, info))) }
        }
    }

    /** The sheet has opened what [WidgetSheetUiState.request] asked for. */
    fun onRequestHandled() {
        local.update { it.copy(request = null) }
    }

    fun onBindResult(allowed: Boolean) {
        val pending = adding ?: return
        if (!allowed) return giveUp(pending, failed = false)
        appWidgets.updateOptions(pending.id, pending.options)
        afterBind(pending)
    }

    fun startConfiguring(activity: Activity, id: Int): Boolean = appWidgets.startConfiguring(activity, id)

    fun onConfigureFailed(id: Int) {
        val pending = adding
        if (pending != null && pending.id == id) giveUp(pending, failed = true) else messageEvents.tryEmit(R.string.widgets_settings_failed)
    }

    private fun afterBind(pending: Adding) {
        val info = appWidgets.info(pending.id) ?: return giveUp(pending, failed = true)
        if (appWidgets.needsConfiguring(info)) {
            local.update { it.copy(request = WidgetRequest.Configure(pending.id)) }
        } else {
            place(pending)
        }
    }

    private fun place(pending: Adding) {
        adding = null
        viewModelScope.launch {
            store.update { WidgetList.add(it, PlacedWidget(pending.id, pending.provider, pending.span)) }
            local.update { it.copy(page = SheetPage.WIDGETS, query = "") }
        }
    }

    private fun giveUp(pending: Adding, failed: Boolean) {
        adding = null
        appWidgets.delete(pending.id)
        if (failed) fail()
    }

    private fun fail() {
        messageEvents.tryEmit(R.string.widgets_add_failed)
    }

    private fun loadCatalog() {
        viewModelScope.launch {
            if (catalog.value == null || local.value.page == SheetPage.ADD) catalog.value = appWidgets.catalog()
        }
    }

    /**
     * Tidies up after the app was away: forgets widgets Android has taken away (their app was removed),
     * and frees ids left from an add that never finished. A widget whose app is only briefly missing,
     * as during an update, keeps its id and comes back.
     */
    private suspend fun prune() = withContext(Dispatchers.IO) {
        val held = appWidgets.heldIds()
        val placed = store.current()
        val gone = placed.filter { widget ->
            val info = appWidgets.info(widget.id)
            (info == null && widget.id !in held) || (info != null && AppWidgets.providerOf(info) != widget.provider)
        }.map { it.id }.toSet()
        if (gone.isNotEmpty()) store.update { WidgetList.remove(it, gone) }
        gone.filter { it in held }.forEach(appWidgets::delete)
        val kept = placed.map { it.id }.toSet() - gone
        if (adding == null) (held - kept).forEach(appWidgets::delete)
    }
}
