package app.minimise.plan.ui

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class PlanDraftTest {
    private fun draft(start: String, end: String) =
        PlanDraft(start = LocalDateTime.parse("2026-12-06T$start"), end = LocalDateTime.parse("2026-12-06T$end"))

    @Test
    fun `a length keeps the start and moves the end`() {
        assertEquals(draft("17:00", "19:00"), draft("17:00", "18:00").lasting(120))
        assertEquals(draft("17:00", "17:10"), draft("17:00", "18:00").lasting(10))
        assertEquals(45L, draft("17:00", "17:45").minutes)
    }

    @Test
    fun `the start moves a quarter hour at a time and keeps the length`() {
        assertEquals(draft("17:15", "18:15"), draft("17:00", "18:00").nudged(later = true))
        assertEquals(draft("16:45", "17:45"), draft("17:00", "18:00").nudged(later = false))
    }

    @Test
    fun `a start between quarters goes to the nearest one that way`() {
        assertEquals(draft("07:15", "07:45"), draft("07:10", "07:40").nudged(later = true))
        assertEquals(draft("07:00", "07:30"), draft("07:10", "07:40").nudged(later = false))
    }

    @Test
    fun `the presets run from ten minutes to three hours`() {
        assertEquals(listOf(10L, 15L, 30L, 60L, 120L, 180L), PlanDraft.LENGTHS)
    }
}
