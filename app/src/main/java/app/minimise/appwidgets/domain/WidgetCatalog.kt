package app.minimise.appwidgets.domain

import app.minimise.apps.domain.AppKind

/** A widget an app offers, as the picker lists it. [provider] is "package/class". */
data class CatalogWidget(
    val provider: String,
    val packageName: String,
    val appLabel: String,
    val label: String,
    val spec: SizeSpec,
    val description: String? = null,
)

/** One app's widgets, under its name. */
data class CatalogApp(val packageName: String, val label: String, val widgets: List<CatalogWidget>)

object WidgetCatalog {
    /**
     * The picker's list: widgets from apps allowed on the sheet ([WidgetRules]), matching [query] on the
     * app's name or the widget's, grouped by app in name order. A match on the app's name lists all its
     * widgets.
     */
    fun group(widgets: List<CatalogWidget>, kinds: Map<String, AppKind>, query: String = ""): List<CatalogApp> {
        val needle = query.trim()
        return widgets
            .filter { WidgetRules.allowed(it.packageName, kinds) }
            .filter { needle.isEmpty() || it.appLabel.contains(needle, ignoreCase = true) || it.label.contains(needle, ignoreCase = true) }
            .groupBy { it.packageName }
            .map { (packageName, ofApp) ->
                CatalogApp(packageName, ofApp.first().appLabel, ofApp.sortedBy { it.label.lowercase() })
            }
            .sortedWith(compareBy({ it.label.lowercase() }, { it.packageName }))
    }
}
