package app.minimise.appwidgets.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetSizingTest {
    /** A phone: four columns of 82dp, as on a 360dp-wide screen with the sheet's margins. */
    private val grid = GridMetrics(columns = 4, cellWidth = 82f, cellHeight = 90f)

    @Test
    fun `the classic launcher sizes land on the cells they were made for`() {
        // Android's old guide: n cells is 70n - 30 dp.
        assertEquals(1, WidgetSizing.cellsFor(40f, grid.cellWidth, grid.gap))
        assertEquals(2, WidgetSizing.cellsFor(110f, grid.cellWidth, grid.gap))
        assertEquals(3, WidgetSizing.cellsFor(180f, grid.cellWidth, grid.gap))
        assertEquals(4, WidgetSizing.cellsFor(250f, grid.cellWidth, grid.gap))
    }

    @Test
    fun `a size exactly one cell wide fits in one cell, after the pixel round trip`() {
        assertEquals(1, WidgetSizing.cellsFor(74.01f, grid.cellWidth, grid.gap))
        assertEquals(2, WidgetSizing.cellsFor(76f, grid.cellWidth, grid.gap))
    }

    @Test
    fun `no size, or a size of zero, is one cell`() {
        assertEquals(1, WidgetSizing.cellsFor(0f, grid.cellWidth, grid.gap))
    }

    @Test
    fun `a widget starts at the cells its app asks for, from Android 12`() {
        val spec = SizeSpec(minWidth = 40f, minHeight = 40f, targetColumns = 3, targetRows = 2)
        assertEquals(Span(3, 2), WidgetSizing.defaultSpan(spec, grid))
    }

    @Test
    fun `without a cell count a widget starts at what its smallest size needs`() {
        val spec = SizeSpec(minWidth = 250f, minHeight = 110f)
        assertEquals(Span(4, 2), WidgetSizing.defaultSpan(spec, grid))
    }

    @Test
    fun `a widget never starts wider than the grid or taller than the most rows`() {
        val spec = SizeSpec(minWidth = 900f, minHeight = 2000f)
        assertEquals(Span(4, WidgetSizing.MAX_ROWS), WidgetSizing.defaultSpan(spec, grid))
    }

    @Test
    fun `a widget that can't be resized keeps its size`() {
        val spec = SizeSpec(minWidth = 180f, minHeight = 110f)
        val limits = WidgetSizing.limits(spec, grid)
        assertEquals(Span(3, 2), limits.min)
        assertEquals(Span(3, 2), limits.max)
        assertFalse(limits.resizable)
        assertEquals(Span(3, 2), WidgetSizing.clamp(Span(1, 5), spec, grid))
    }

    @Test
    fun `a resizable widget shrinks to its smallest resize size and grows to the grid`() {
        val spec = SizeSpec(
            minWidth = 250f,
            minHeight = 180f,
            minResizeWidth = 110f,
            minResizeHeight = 40f,
            resizesHorizontally = true,
            resizesVertically = true,
        )
        val limits = WidgetSizing.limits(spec, grid)
        assertEquals(Span(2, 1), limits.min)
        assertEquals(Span(4, WidgetSizing.MAX_ROWS), limits.max)
        assertTrue(limits.resizable)
    }

    @Test
    fun `a largest resize size caps how far it grows`() {
        val spec = SizeSpec(
            minWidth = 110f,
            minHeight = 40f,
            // 3 cells are 238dp wide, 4 are 320dp; 2 rows are 172dp tall, 3 are 262dp.
            maxResizeWidth = 250f,
            maxResizeHeight = 200f,
            resizesHorizontally = true,
            resizesVertically = true,
        )
        assertEquals(Span(3, 2), WidgetSizing.limits(spec, grid).max)
    }

    @Test
    fun `a smallest resize size larger than the normal smallest size is ignored`() {
        val spec = SizeSpec(minWidth = 110f, minHeight = 40f, minResizeWidth = 250f, resizesHorizontally = true)
        assertEquals(2, WidgetSizing.limits(spec, grid).min.columns)
    }

    @Test
    fun `resizing only one way leaves the other fixed`() {
        val spec = SizeSpec(minWidth = 110f, minHeight = 110f, minResizeWidth = 40f, resizesHorizontally = true)
        val limits = WidgetSizing.limits(spec, grid)
        assertEquals(Span(1, 2), limits.min)
        assertEquals(Span(4, 2), limits.max)
    }

    @Test
    fun `a widget wider than a narrower grid is narrowed to fit`() {
        val spec = SizeSpec(minWidth = 40f, minHeight = 40f, resizesHorizontally = true, resizesVertically = true)
        assertEquals(Span(4, 3), WidgetSizing.clamp(Span(6, 3), spec, grid))
    }

    @Test
    fun `the size a widget is drawn at leaves out the gap`() {
        assertEquals(2 * 82f - GridMetrics.DEFAULT_GAP, grid.widthOf(Span(2, 1)))
        assertEquals(90f - GridMetrics.DEFAULT_GAP, grid.heightOf(Span(2, 1)))
    }

    @Test
    fun `a span reads as columns by rows`() {
        assertEquals("4 × 2", Span(4, 2).toString())
    }
}
