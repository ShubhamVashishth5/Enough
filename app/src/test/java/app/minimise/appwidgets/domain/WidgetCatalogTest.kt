package app.minimise.appwidgets.domain

import app.minimise.apps.domain.AppKind
import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetCatalogTest {
    private val spec = SizeSpec(minWidth = 110f, minHeight = 40f)
    private fun widget(packageName: String, appLabel: String, label: String) =
        CatalogWidget("$packageName/.$label", packageName, appLabel, label, spec)

    private val homeFavourites = widget("com.google.android.apps.chromecast.app", "Google Home", "Favourites")
    private val homeDevice = widget("com.google.android.apps.chromecast.app", "Google Home", "Device")
    private val clock = widget("com.google.android.deskclock", "Clock", "Digital clock")
    private val youtube = widget("com.google.android.youtube", "YouTube", "Search")
    private val all = listOf(homeFavourites, clock, youtube, homeDevice)

    @Test
    fun `widgets are grouped by app, apps and widgets in name order`() {
        val apps = WidgetCatalog.group(all, emptyMap())
        assertEquals(listOf("Clock", "Google Home", "YouTube"), apps.map { it.label })
        assertEquals(listOf(homeDevice, homeFavourites), apps[1].widgets)
    }

    @Test
    fun `Vault and Hidden apps aren't listed`() {
        val kinds = mapOf("com.google.android.youtube" to AppKind.VAULT, "com.google.android.deskclock" to AppKind.HIDDEN)
        assertEquals(listOf("Google Home"), WidgetCatalog.group(all, kinds).map { it.label })
    }

    @Test
    fun `a search matches the widget's name or the app's, ignoring case`() {
        assertEquals(listOf(clock), WidgetCatalog.group(all, emptyMap(), "DIGITAL").flatMap { it.widgets })
        assertEquals(listOf(homeDevice, homeFavourites), WidgetCatalog.group(all, emptyMap(), " home ").flatMap { it.widgets })
    }

    @Test
    fun `a search with no match lists nothing`() {
        assertEquals(emptyList<CatalogApp>(), WidgetCatalog.group(all, emptyMap(), "weather"))
    }
}
