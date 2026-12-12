package app.minimise.appwidgets.domain

/** Where a widget sits on the grid: its top left cell, counted from 0, and its size. */
data class Placement(val column: Int, val row: Int, val span: Span)

/** Every widget's place, in the order given, and how many rows they take up in all. */
data class GridLayout(val placements: List<Placement>, val rows: Int)

object WidgetGrid {
    /**
     * Places [spans] in order. Each goes in the first free spot, reading left to right and top to bottom,
     * that isn't before the one placed just before it: the sheet keeps the user's order, and a narrow
     * widget can still sit beside the one before it rather than under it. A span wider than [columns]
     * is narrowed to fit.
     */
    fun pack(spans: List<Span>, columns: Int): GridLayout {
        require(columns > 0) { "A grid needs at least one column" }
        val taken = mutableListOf<BooleanArray>()
        fun free(row: Int, column: Int): Boolean = row >= taken.size || !taken[row][column]
        fun take(row: Int, column: Int) {
            while (row >= taken.size) taken += BooleanArray(columns)
            taken[row][column] = true
        }

        var from = 0
        val placements = spans.map { requested ->
            val span = Span(requested.columns.coerceIn(1, columns), requested.rows.coerceAtLeast(1))
            var index = from
            while (true) {
                val row = index / columns
                val column = index % columns
                val fits = column + span.columns <= columns &&
                    (row until row + span.rows).all { r -> (column until column + span.columns).all { c -> free(r, c) } }
                if (fits) break
                index++
            }
            val row = index / columns
            val column = index % columns
            for (r in row until row + span.rows) for (c in column until column + span.columns) take(r, c)
            from = index
            Placement(column, row, span)
        }
        return GridLayout(placements, rows = placements.maxOfOrNull { it.row + it.span.rows } ?: 0)
    }
}
