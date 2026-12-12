package app.minimise.appwidgets.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetGridTest {
    @Test
    fun `no widgets take no rows`() {
        assertEquals(GridLayout(emptyList(), rows = 0), WidgetGrid.pack(emptyList(), columns = 4))
    }

    @Test
    fun `full-width widgets stack one under another`() {
        val layout = WidgetGrid.pack(listOf(Span(4, 2), Span(4, 1)), columns = 4)
        assertEquals(listOf(Placement(0, 0, Span(4, 2)), Placement(0, 2, Span(4, 1))), layout.placements)
        assertEquals(3, layout.rows)
    }

    @Test
    fun `narrow widgets sit side by side`() {
        val layout = WidgetGrid.pack(listOf(Span(2, 2), Span(2, 2)), columns = 4)
        assertEquals(listOf(Placement(0, 0, Span(2, 2)), Placement(2, 0, Span(2, 2))), layout.placements)
        assertEquals(2, layout.rows)
    }

    @Test
    fun `small widgets fill the space beside a tall one`() {
        val layout = WidgetGrid.pack(listOf(Span(2, 2), Span(2, 1), Span(2, 1)), columns = 4)
        assertEquals(
            listOf(Placement(0, 0, Span(2, 2)), Placement(2, 0, Span(2, 1)), Placement(2, 1, Span(2, 1))),
            layout.placements,
        )
        assertEquals(2, layout.rows)
    }

    @Test
    fun `a widget never goes before the one placed before it, so the order holds`() {
        // The 1 × 1 would fit in the gap at the top right, but that's before the 4 × 1.
        val layout = WidgetGrid.pack(listOf(Span(3, 1), Span(4, 1), Span(1, 1)), columns = 4)
        assertEquals(
            listOf(Placement(0, 0, Span(3, 1)), Placement(0, 1, Span(4, 1)), Placement(0, 2, Span(1, 1))),
            layout.placements,
        )
    }

    @Test
    fun `a widget too wide for the grid is narrowed to fit`() {
        val layout = WidgetGrid.pack(listOf(Span(6, 1)), columns = 4)
        assertEquals(listOf(Placement(0, 0, Span(4, 1))), layout.placements)
    }

    @Test
    fun `a widget that doesn't fit beside the one before goes onto the next row`() {
        val layout = WidgetGrid.pack(listOf(Span(3, 1), Span(2, 1)), columns = 4)
        assertEquals(Placement(0, 1, Span(2, 1)), layout.placements[1])
        assertEquals(2, layout.rows)
    }
}
