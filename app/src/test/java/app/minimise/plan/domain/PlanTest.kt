package app.minimise.plan.domain

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanTest {
    private var nextId = 1L
    private fun plan(title: String, start: String, end: String) =
        Plan(id = nextId++, title = title, start = LocalDateTime.parse(start), end = LocalDateTime.parse(end))

    private val at = LocalDateTime.parse("2026-12-06T13:30")

    @Test
    fun `now is the plan under way and next the first still to start`() {
        val gym = plan("Gym", "2026-12-06T13:00", "2026-12-06T14:00")
        val call = plan("Call", "2026-12-06T20:30", "2026-12-06T21:00")
        val dinner = plan("Dinner", "2026-12-06T19:00", "2026-12-06T20:00")
        val done = plan("Breakfast", "2026-12-06T08:00", "2026-12-06T08:30")
        assertEquals(PlanNow(now = gym, next = dinner), PlanNow.at(at, listOf(call, done, dinner, gym)))
    }

    @Test
    fun `a plan ending now is over and one starting now is under way`() {
        val ended = plan("Ended", "2026-12-06T12:30", "2026-12-06T13:30")
        val starting = plan("Starting", "2026-12-06T13:30", "2026-12-06T14:00")
        assertEquals(PlanNow(now = starting, next = null), PlanNow.at(at, listOf(ended, starting)))
    }

    @Test
    fun `inside a longer plan, the one that started last is now`() {
        val work = plan("Work", "2026-12-06T09:00", "2026-12-06T18:00")
        val lunch = plan("Lunch", "2026-12-06T13:00", "2026-12-06T14:00")
        assertEquals(lunch, PlanNow.at(at, listOf(work, lunch)).now)
    }

    @Test
    fun `nothing planned shows nothing`() {
        assertEquals(PlanNow(null, null), PlanNow.at(at, emptyList()))
    }

    @Test
    fun `plans apart each get the full width`() {
        val a = plan("A", "2026-12-06T09:00", "2026-12-06T10:00")
        val b = plan("B", "2026-12-06T10:00", "2026-12-06T11:00")
        assertEquals(listOf(Lane(0, 1), Lane(0, 1)), PlanLanes.of(listOf(a, b)))
    }

    @Test
    fun `overlapping plans share the width, the longer on the left`() {
        val lunch = plan("Lunch", "2026-12-06T13:00", "2026-12-06T14:00")
        val work = plan("Work", "2026-12-06T13:00", "2026-12-06T18:00")
        assertEquals(listOf(Lane(1, 2), Lane(0, 2)), PlanLanes.of(listOf(lunch, work)))
    }

    @Test
    fun `a freed column is used again, and the group keeps its width`() {
        val work = plan("Work", "2026-12-06T09:00", "2026-12-06T17:00")
        val standup = plan("Standup", "2026-12-06T09:30", "2026-12-06T10:00")
        val review = plan("Review", "2026-12-06T09:45", "2026-12-06T10:30")
        val lunch = plan("Lunch", "2026-12-06T13:00", "2026-12-06T14:00")
        val evening = plan("Evening", "2026-12-06T18:00", "2026-12-06T19:00")
        assertEquals(
            listOf(Lane(0, 3), Lane(1, 3), Lane(2, 3), Lane(1, 3), Lane(0, 1)),
            PlanLanes.of(listOf(work, standup, review, lunch, evening)),
        )
    }

    @Test
    fun `the day runs from its start to the same time the next morning`() {
        val day = PlanDay(LocalDate.parse("2026-12-06"), LocalTime.of(4, 0))
        assertEquals(LocalDateTime.parse("2026-12-06T04:00"), day.from)
        assertEquals(LocalDateTime.parse("2026-12-07T04:00"), day.until)
        assertEquals(LocalDateTime.parse("2026-12-06T22:00"), day.at(LocalTime.of(22, 0)))
        assertEquals(LocalDateTime.parse("2026-12-07T01:00"), day.at(LocalTime.of(1, 0)))
        assertTrue(day.contains(LocalDateTime.parse("2026-12-07T03:59")))
        assertFalse(day.contains(LocalDateTime.parse("2026-12-07T04:00")))
    }

    @Test
    fun `minutes into the day are held to the day`() {
        val day = PlanDay(LocalDate.parse("2026-12-06"), LocalTime.of(4, 0))
        assertEquals(0L, day.minutesInto(LocalDateTime.parse("2026-12-05T23:00")))
        assertEquals(90L, day.minutesInto(LocalDateTime.parse("2026-12-06T05:30")))
        assertEquals(PlanDay.MINUTES, day.minutesInto(LocalDateTime.parse("2026-12-07T09:00")))
    }

    @Test
    fun `a time after midnight belongs to the day before`() {
        val start = LocalTime.of(4, 0)
        assertEquals(LocalDate.parse("2026-12-05"), PlanDay.of(LocalDateTime.parse("2026-12-06T01:30"), start).date)
        assertEquals(LocalDate.parse("2026-12-06"), PlanDay.of(LocalDateTime.parse("2026-12-06T04:00"), start).date)
    }

    @Test
    fun `an end earlier than the start is the next day`() {
        val start = LocalDateTime.parse("2026-12-06T23:00")
        assertEquals(LocalDateTime.parse("2026-12-07T01:00"), PlanDay.endAfter(start, LocalTime.of(1, 0)))
        assertEquals(LocalDateTime.parse("2026-12-06T23:30"), PlanDay.endAfter(start, LocalTime.of(23, 30)))
        assertEquals(LocalDateTime.parse("2026-12-07T23:00"), PlanDay.endAfter(start, LocalTime.of(23, 0)))
    }

    @Test
    fun `overlap and under way leave out the end`() {
        val gym = plan("Gym", "2026-12-06T13:00", "2026-12-06T14:00")
        assertTrue(gym.isOnAt(LocalDateTime.parse("2026-12-06T13:00")))
        assertFalse(gym.isOnAt(LocalDateTime.parse("2026-12-06T14:00")))
        assertFalse(gym.overlaps(LocalDateTime.parse("2026-12-06T14:00"), LocalDateTime.parse("2026-12-06T15:00")))
        assertNull(PlanNow.at(LocalDateTime.parse("2026-12-06T14:00"), listOf(gym)).now)
    }
}
