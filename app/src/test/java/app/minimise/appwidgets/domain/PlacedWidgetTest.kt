package app.minimise.appwidgets.domain

import app.minimise.apps.domain.AppKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PlacedWidgetTest {
    private val clock = PlacedWidget(1, "com.google.android.deskclock/com.android.alarmclock.DigitalAppWidgetProvider", Span(2, 1))
    private val home = PlacedWidget(2, "com.google.android.apps.chromecast.app/.widget.FavoritesWidget", Span(4, 2))
    private val notes = PlacedWidget(3, "com.example.notes/.NotesWidget", Span(2, 2))
    private val widgets = listOf(clock, home, notes)

    @Test
    fun `the package is the part of the provider before the slash`() {
        assertEquals("com.google.android.deskclock", clock.packageName)
    }

    @Test
    fun `a widget moves earlier and later, and no further than either end`() {
        assertEquals(listOf(home, clock, notes), WidgetList.move(widgets, id = 2, by = -1))
        assertEquals(listOf(clock, notes, home), WidgetList.move(widgets, id = 2, by = 1))
        assertSame(widgets, WidgetList.move(widgets, id = 1, by = -1))
        assertEquals(listOf(clock, home, notes), WidgetList.move(widgets, id = 3, by = 5))
    }

    @Test
    fun `changes to a widget that isn't there leave the list alone`() {
        assertSame(widgets, WidgetList.move(widgets, id = 9, by = 1))
        assertEquals(widgets, WidgetList.resize(widgets, id = 9, span = Span(1, 1)))
        assertEquals(widgets, WidgetList.remove(widgets, setOf(9)))
    }

    @Test
    fun `resizing changes only that widget`() {
        assertEquals(listOf(clock, home.copy(span = Span(3, 3)), notes), WidgetList.resize(widgets, id = 2, span = Span(3, 3)))
    }

    @Test
    fun `removing takes out every widget asked for`() {
        assertEquals(listOf(home), WidgetList.remove(widgets, setOf(1, 3)))
    }

    @Test
    fun `a new widget goes at the end, and an id already there is replaced`() {
        val added = PlacedWidget(4, "com.example/.W", Span(1, 1))
        assertEquals(widgets + added, WidgetList.add(widgets, added))
        val replaced = clock.copy(span = Span(4, 1))
        assertEquals(listOf(home, notes, replaced), WidgetList.add(widgets, replaced))
    }

    @Test
    fun `Vault and Hidden apps' widgets are neither offered nor shown`() {
        val kinds = mapOf(
            "com.google.android.deskclock" to AppKind.TOOL,
            "com.google.android.apps.chromecast.app" to AppKind.VAULT,
            "com.example.notes" to AppKind.HIDDEN,
        )
        assertEquals(listOf(clock), WidgetRules.shown(widgets, kinds))
        assertFalse(WidgetRules.allowed("com.google.android.apps.chromecast.app", kinds))
    }

    @Test
    fun `Breathe apps' widgets are allowed, as the gate pauses the app when a widget opens it`() {
        assertTrue(WidgetRules.allowed("com.example.notes", mapOf("com.example.notes" to AppKind.BREATHE)))
    }

    @Test
    fun `a widget from an app with no icon in the launcher is allowed`() {
        assertTrue(WidgetRules.allowed("com.android.widgetonly", emptyMap()))
    }

    @Test
    fun `the list reads back the same, in order`() {
        assertEquals(widgets, PlacedWidgetCodec.decode(PlacedWidgetCodec.encode(widgets)))
    }

    @Test
    fun `nothing stored, or something unreadable, is no widgets`() {
        assertEquals(emptyList<PlacedWidget>(), PlacedWidgetCodec.decode(null))
        assertEquals(emptyList<PlacedWidget>(), PlacedWidgetCodec.decode(""))
        assertEquals(emptyList<PlacedWidget>(), PlacedWidgetCodec.decode("not json"))
        assertEquals(emptyList<PlacedWidget>(), PlacedWidgetCodec.decode("""{"id":1}"""))
    }

    @Test
    fun `stored sizes out of range are brought back in, and a repeated id is kept once`() {
        val text = """[
            {"id":1,"provider":"a/.W","span":{"columns":0,"rows":40}},
            {"id":1,"provider":"a/.W","span":{"columns":2,"rows":2}},
            {"id":2,"provider":"no-slash","span":{"columns":2,"rows":2}}
        ]"""
        assertEquals(listOf(PlacedWidget(1, "a/.W", Span(1, WidgetSizing.MAX_ROWS))), PlacedWidgetCodec.decode(text))
    }

    @Test
    fun `fields a newer version adds are ignored`() {
        val text = """[{"id":5,"provider":"a/.W","span":{"columns":2,"rows":1,"depth":3},"pinned":true}]"""
        assertEquals(listOf(PlacedWidget(5, "a/.W", Span(2, 1))), PlacedWidgetCodec.decode(text))
    }
}
