package app.minimise.core.ui

import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class TimeGridTest {
    private lateinit var locale: Locale

    @Before
    fun pinLocale() {
        locale = Locale.getDefault()
        Locale.setDefault(Locale.US)
    }

    @After
    fun restoreLocale() = Locale.setDefault(locale)

    @Test
    fun `a 24-hour clock shows every hour, six to a row, the afternoon from the third`() {
        val rows = TimeGrid.hourRows(is24Hour = true)
        assertEquals((0 until 24).toList(), rows.flatten())
        assertEquals(listOf(6, 6, 6, 6), rows.map { it.size })
        assertEquals(12, rows[TimeGrid.MIDDAY_ROW].first())
        assertEquals(listOf("00", "17", "23"), listOf(0, 17, 23).map { TimeGrid.hourText(it, is24Hour = true) })
    }

    @Test
    fun `a 12-hour clock shares twelve hours between AM and PM`() {
        val rows = TimeGrid.hourRows(is24Hour = false)
        assertEquals(listOf(listOf("12", "1", "2", "3", "4", "5"), listOf("6", "7", "8", "9", "10", "11")), rows.map { row -> row.map { TimeGrid.hourText(it, is24Hour = false) } })
        assertEquals(listOf("AM", "PM"), listOf(false, true).map { TimeGrid.periodText(pm = it) })
    }

    @Test
    fun `minutes go five at a time, with a colon`() {
        assertEquals(12, TimeGrid.MINUTES.size)
        assertEquals(listOf(":00", ":05", ":55"), listOf(0, 5, 55).map(TimeGrid::minuteText))
    }
}
