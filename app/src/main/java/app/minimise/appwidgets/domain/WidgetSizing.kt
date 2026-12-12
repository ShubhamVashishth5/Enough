package app.minimise.appwidgets.domain

import kotlin.math.ceil
import kotlin.math.floor
import kotlinx.serialization.Serializable

/** A widget's size on the sheet, in cells. */
@Serializable
data class Span(val columns: Int, val rows: Int) {
    override fun toString(): String = "$columns × $rows"
}

/**
 * What a widget's app says about its size, in dp (Android gives pixels; the data layer converts). A
 * size of 0 means the app didn't give one.
 */
data class SizeSpec(
    val minWidth: Float,
    val minHeight: Float,
    val minResizeWidth: Float = 0f,
    val minResizeHeight: Float = 0f,
    val maxResizeWidth: Float = 0f,
    val maxResizeHeight: Float = 0f,
    /** The size in cells the app would like, from Android 12. 0: not given. */
    val targetColumns: Int = 0,
    val targetRows: Int = 0,
    val resizesHorizontally: Boolean = false,
    val resizesVertically: Boolean = false,
)

/**
 * The sheet's grid: how many columns fit across, each cell's size in dp, and the [gap] between two
 * widgets, which comes out of every widget's own size.
 */
data class GridMetrics(val columns: Int, val cellWidth: Float, val cellHeight: Float, val gap: Float = DEFAULT_GAP) {
    /** The size in dp a widget of [span] is drawn at, once the gap around it is taken off. */
    fun widthOf(span: Span): Float = span.columns * cellWidth - gap

    fun heightOf(span: Span): Float = span.rows * cellHeight - gap

    companion object {
        const val DEFAULT_GAP = 8f
    }
}

/** The smallest and largest a widget can be made, in cells. */
data class SpanLimits(val min: Span, val max: Span) {
    val resizable: Boolean get() = min != max
}

/**
 * Turns what a widget's app asks for into cells, the way launchers do: enough cells to hold the
 * smallest size the app says it needs, no more columns than the grid has, and a fixed size for a widget
 * its app says can't be resized.
 */
object WidgetSizing {
    /** The tallest a widget can be made: any more and it fills the whole sheet. */
    const val MAX_ROWS = 6

    /** The fewest cells that hold [sizeDp], counting the gap that comes out of them. Never under 1. */
    fun cellsFor(sizeDp: Float, cellDp: Float, gap: Float): Int =
        if (sizeDp <= 0f) 1 else ceil((sizeDp + gap) / cellDp - ROUNDING).toInt().coerceAtLeast(1)

    /** The most cells that stay within [sizeDp]. Never under 1. */
    private fun cellsWithin(sizeDp: Float, cellDp: Float, gap: Float): Int =
        floor((sizeDp + gap) / cellDp + ROUNDING).toInt().coerceAtLeast(1)

    /** The size a widget starts at: the app's own choice in cells if it gave one, else what its smallest size needs. */
    fun defaultSpan(spec: SizeSpec, grid: GridMetrics): Span {
        val columns = if (spec.targetColumns > 0) spec.targetColumns else cellsFor(spec.minWidth, grid.cellWidth, grid.gap)
        val rows = if (spec.targetRows > 0) spec.targetRows else cellsFor(spec.minHeight, grid.cellHeight, grid.gap)
        return Span(columns.coerceIn(1, grid.columns), rows.coerceIn(1, MAX_ROWS))
    }

    fun limits(spec: SizeSpec, grid: GridMetrics): SpanLimits {
        val start = defaultSpan(spec, grid)
        val (minColumns, maxColumns) = range(
            resizes = spec.resizesHorizontally,
            start = start.columns,
            min = spec.minWidth,
            minResize = spec.minResizeWidth,
            maxResize = spec.maxResizeWidth,
            cell = grid.cellWidth,
            gap = grid.gap,
            most = grid.columns,
        )
        val (minRows, maxRows) = range(
            resizes = spec.resizesVertically,
            start = start.rows,
            min = spec.minHeight,
            minResize = spec.minResizeHeight,
            maxResize = spec.maxResizeHeight,
            cell = grid.cellHeight,
            gap = grid.gap,
            most = MAX_ROWS,
        )
        return SpanLimits(min = Span(minColumns, minRows), max = Span(maxColumns, maxRows))
    }

    /** [span] made to fit [spec]'s limits on [grid]: after a resize, or when the grid has fewer columns than before. */
    fun clamp(span: Span, spec: SizeSpec, grid: GridMetrics): Span {
        val limits = limits(spec, grid)
        return Span(
            columns = span.columns.coerceIn(limits.min.columns, limits.max.columns),
            rows = span.rows.coerceIn(limits.min.rows, limits.max.rows),
        )
    }

    /**
     * One direction's smallest and largest number of cells. A widget that doesn't resize this way keeps
     * [start]. One that does can shrink to its smallest resize size (never past its normal smallest
     * size, as some apps give a larger one by mistake) and grow to its largest, or else to [most].
     */
    private fun range(
        resizes: Boolean,
        start: Int,
        min: Float,
        minResize: Float,
        maxResize: Float,
        cell: Float,
        gap: Float,
        most: Int,
    ): Pair<Int, Int> {
        if (!resizes) return start to start
        val smallest = if (minResize > 0f) minOf(minResize, min.takeIf { it > 0f } ?: minResize) else min
        val low = cellsFor(smallest, cell, gap).coerceIn(1, most)
        val high = if (maxResize > 0f) cellsWithin(maxResize, cell, gap).coerceIn(low, most) else most
        return minOf(low, start) to maxOf(high, start).coerceAtMost(most)
    }

    /** Sizes given in whole dp land a hair over a cell boundary after the pixel round trip. */
    private const val ROUNDING = 0.02f
}
