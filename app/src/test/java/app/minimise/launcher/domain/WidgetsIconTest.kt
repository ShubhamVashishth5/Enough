package app.minimise.launcher.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetsIconTest {
    private val widgets = Shortcut(ShortcutIcon.WIDGETS)

    @Test
    fun `switching widgets on adds the icon at the end`() {
        val on = WidgetsIcon.set(Shortcut.DEFAULTS, on = true)
        assertEquals(Shortcut.DEFAULTS + widgets, on)
        assertTrue(WidgetsIcon.isOn(on))
    }

    @Test
    fun `switching on twice adds it once`() {
        val on = WidgetsIcon.set(Shortcut.DEFAULTS + widgets, on = true)
        assertEquals(Shortcut.DEFAULTS + widgets, on)
    }

    @Test
    fun `switching widgets off takes the icon away wherever it is, and leaves the rest`() {
        val list = listOf(Shortcut(ShortcutIcon.PHONE), widgets, Shortcut(ShortcutIcon.CAMERA))
        assertEquals(listOf(Shortcut(ShortcutIcon.PHONE), Shortcut(ShortcutIcon.CAMERA)), WidgetsIcon.set(list, on = false))
    }

    @Test
    fun `with every place taken there's no room, and switching on changes nothing`() {
        val full = ShortcutIcon.entries.filterNot { it.opensWidgets }.take(Shortcut.MAX).map { Shortcut(it) }
        assertFalse(WidgetsIcon.fits(full))
        assertEquals(full, WidgetsIcon.set(full, on = true))
    }

    @Test
    fun `the icon already there always fits, even in a full row`() {
        val full = ShortcutIcon.entries.filterNot { it.opensWidgets }.take(Shortcut.MAX - 1).map { Shortcut(it) } + widgets
        assertTrue(WidgetsIcon.fits(full))
    }

    @Test
    fun `the widgets icon reads back from storage like any other`() {
        val list = listOf(Shortcut(ShortcutIcon.PHONE), widgets)
        assertEquals(list, ShortcutCodec.decode(ShortcutCodec.encode(list)))
    }
}
