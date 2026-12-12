package app.minimise.appwidgets.domain

import app.minimise.apps.domain.AppKind
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * A widget on the sheet: the id Android gave it when it was added, the widget it is ([provider], as
 * "package/class"), and its size in cells. The sheet shows them in list order.
 */
@Serializable
data class PlacedWidget(val id: Int, val provider: String, val span: Span) {
    val packageName: String get() = provider.substringBefore('/')
}

/** Changes to the sheet's list. Each returns the list unchanged when [id] isn't in it. */
object WidgetList {
    /** Moves the widget [by] places, earlier (negative) or later; no further than either end. */
    fun move(widgets: List<PlacedWidget>, id: Int, by: Int): List<PlacedWidget> {
        val from = widgets.indexOfFirst { it.id == id }
        if (from < 0) return widgets
        val to = (from + by).coerceIn(0, widgets.lastIndex)
        if (to == from) return widgets
        return widgets.toMutableList().apply { add(to, removeAt(from)) }
    }

    fun resize(widgets: List<PlacedWidget>, id: Int, span: Span): List<PlacedWidget> =
        widgets.map { if (it.id == id) it.copy(span = span) else it }

    fun remove(widgets: List<PlacedWidget>, ids: Set<Int>): List<PlacedWidget> = widgets.filterNot { it.id in ids }

    /** Adds [widget] at the end; one already there with the same id is replaced. */
    fun add(widgets: List<PlacedWidget>, widget: PlacedWidget): List<PlacedWidget> = widgets.filterNot { it.id == widget.id } + widget
}

/**
 * Which apps' widgets the sheet offers and shows: never a Vault app's, as a Vault app never sits on home,
 * and never a Hidden app's. A widget from an app that isn't in the launcher's list (some widgets come
 * from apps with no icon) is fine: it can't be in the Vault.
 */
object WidgetRules {
    fun allowed(packageName: String, kinds: Map<String, AppKind>): Boolean =
        when (kinds[packageName]) {
            AppKind.VAULT, AppKind.HIDDEN -> false
            AppKind.TOOL, AppKind.BREATHE, null -> true
        }

    /** The widgets to show: an app that has gone into the Vault takes its widget off the sheet until it comes out. */
    fun shown(widgets: List<PlacedWidget>, kinds: Map<String, AppKind>): List<PlacedWidget> =
        widgets.filter { allowed(it.packageName, kinds) }
}

/** The sheet's list as one stored string. Anything unreadable reads as no widgets rather than failing. */
object PlacedWidgetCodec {
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(PlacedWidget.serializer())

    fun encode(widgets: List<PlacedWidget>): String = json.encodeToString(serializer, widgets)

    fun decode(text: String?): List<PlacedWidget> {
        if (text.isNullOrBlank()) return emptyList()
        val widgets = try {
            json.decodeFromString(serializer, text)
        } catch (e: SerializationException) {
            return emptyList()
        } catch (e: IllegalArgumentException) {
            return emptyList()
        }
        return widgets
            .filter { it.provider.contains('/') }
            .distinctBy { it.id }
            .map { it.copy(span = Span(it.span.columns.coerceAtLeast(1), it.span.rows.coerceIn(1, WidgetSizing.MAX_ROWS))) }
    }
}
