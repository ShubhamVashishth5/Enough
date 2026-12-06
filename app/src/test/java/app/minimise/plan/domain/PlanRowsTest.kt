package app.minimise.plan.domain

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Test

class PlanRowsTest {
    private val day = PlanDay(LocalDate.parse("2026-12-06"), LocalTime.of(4, 0))
    private var nextId = 1L
    private fun plan(title: String, start: String, end: String) =
        Plan(id = nextId++, title = title, start = time(start), end = time(end))

    private fun time(text: String): LocalDateTime =
        if (text.contains('T')) LocalDateTime.parse(text) else LocalDateTime.parse("2026-12-06T$text")

    private fun free(from: String, until: String) = PlanRow.Free(time(from), time(until))

    @Test
    fun `a day with nothing planned is one free row`() {
        assertEquals(listOf(free("04:00", "2026-12-07T04:00")), PlanRows.of(day, emptyList()))
    }

    @Test
    fun `long gaps fold and plans close together share a row`() {
        val gym = plan("Gym", "07:00", "08:00")
        val standup = plan("Standup", "10:00", "10:30")
        val review = plan("Review", "10:45", "11:30")
        val call = plan("Call", "17:00", "18:00")
        assertEquals(
            listOf(
                free("04:00", "07:00"),
                PlanRow.Busy(time("07:00"), time("08:00"), listOf(gym)),
                free("08:00", "10:00"),
                PlanRow.Busy(time("10:00"), time("11:30"), listOf(standup, review)),
                free("11:30", "17:00"),
                PlanRow.Busy(time("17:00"), time("18:00"), listOf(call)),
                free("18:00", "2026-12-07T04:00"),
            ),
            PlanRows.of(day, listOf(call, review, gym, standup)),
        )
    }

    @Test
    fun `overlapping plans share a row that lasts until the last one ends`() {
        val work = plan("Work", "09:00", "17:00")
        val lunch = plan("Lunch", "13:00", "14:00")
        val rows = PlanRows.of(day, listOf(lunch, work))
        assertEquals(PlanRow.Busy(time("09:00"), time("17:00"), listOf(work, lunch)), rows[1])
    }

    @Test
    fun `a short gap at either end of the day stays with the plans beside it`() {
        val early = plan("Run", "04:30", "05:30")
        val late = plan("Read", "2026-12-07T02:00", "2026-12-07T03:15")
        val rows = PlanRows.of(day, listOf(early, late))
        assertEquals(PlanRow.Busy(time("04:00"), time("05:30"), listOf(early)), rows.first())
        assertEquals(PlanRow.Busy(time("2026-12-07T02:00"), time("2026-12-07T04:00"), listOf(late)), rows.last())
    }

    @Test
    fun `plans running into the day before or after are cut at the day's edges`() {
        val night = plan("Sleep", "2026-12-05T23:00", "07:00")
        val rows = PlanRows.of(day, listOf(night))
        assertEquals(PlanRow.Busy(time("04:00"), time("07:00"), listOf(night)), rows.first())
        assertEquals(free("07:00", "2026-12-07T04:00"), rows.last())
    }

    @Test
    fun `adding to free time under way starts at the next hour, or quarter hour`() {
        val afternoon = free("11:30", "17:00")
        assertEquals(time("14:00"), PlanRows.startFor(afternoon, day, now = time("13:20")))
        assertEquals(time("16:45"), PlanRows.startFor(afternoon, day, now = time("16:40")))
        assertEquals(time("16:55"), PlanRows.startFor(afternoon, day, now = time("16:55:30")))
    }

    @Test
    fun `adding to the stretch that opens the day starts in the morning, or just before the first plan`() {
        assertEquals(time("09:00"), PlanRows.startFor(free("04:00", "2026-12-07T04:00"), day, now = null))
        assertEquals(time("06:00"), PlanRows.startFor(free("04:00", "07:00"), day, now = null))
    }

    @Test
    fun `adding to other free time starts straight after the plans before it`() {
        assertEquals(time("18:00"), PlanRows.startFor(free("18:00", "2026-12-07T04:00"), day, now = time("13:00")))
    }

    @Test
    fun `a tap in a row's empty space goes back to the quarter hour`() {
        val row = PlanRow.Busy(time("10:00"), time("11:30"), emptyList())
        assertEquals(time("10:30"), PlanRows.timeIn(row, 40))
        assertEquals(time("10:00"), PlanRows.timeIn(row, -5))
        assertEquals(time("11:30"), PlanRows.timeIn(row, 500))
        val odd = PlanRow.Busy(time("07:10"), time("08:00"), emptyList())
        assertEquals(time("07:10"), PlanRows.timeIn(odd, 2))
    }
}
