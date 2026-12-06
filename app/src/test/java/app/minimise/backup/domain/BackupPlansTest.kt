package app.minimise.backup.domain

import app.minimise.plan.domain.Plan
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class BackupPlansTest {
    private val from = LocalDateTime.parse("2026-12-06T04:00")

    @Test
    fun `plans go in in time order and come back the same`() {
        val call = Plan(id = 7, title = "Call home", start = LocalDateTime.parse("2026-12-06T20:30"), end = LocalDateTime.parse("2026-12-06T21:00"))
        val gym = Plan(id = 3, title = "Gym", start = LocalDateTime.parse("2026-12-06T07:00"), end = LocalDateTime.parse("2026-12-06T08:00"))
        val written = BackupPlans.toBackup(listOf(call, gym))
        assertEquals(
            listOf(Backup.Plan("Gym", "2026-12-06T07:00", "2026-12-06T08:00"), Backup.Plan("Call home", "2026-12-06T20:30", "2026-12-06T21:00")),
            written,
        )
        // Ids are this phone's own, so restored plans come back new.
        assertEquals(listOf(gym.copy(id = 0), call.copy(id = 0)), BackupPlans.fromBackup(written, from))
    }

    @Test
    fun `plans over before today, without a title, or with times that don't read are left out`() {
        val items = listOf(
            Backup.Plan("Yesterday", "2026-12-05T18:00", "2026-12-05T19:00"),
            Backup.Plan("Late last night", "2026-12-06T03:00", "2026-12-06T04:00"),
            Backup.Plan("  ", "2026-12-06T09:00", "2026-12-06T10:00"),
            Backup.Plan("Broken", "tomorrow", "2026-12-06T10:00"),
            Backup.Plan("Backwards", "2026-12-06T10:00", "2026-12-06T09:00"),
            Backup.Plan("Still going", "2026-12-06T03:00", "2026-12-06T05:00"),
        )
        assertEquals(listOf("Still going"), BackupPlans.fromBackup(items, from).map { it.title })
    }

    @Test
    fun `a title is trimmed and kept to the longest a plan can have`() {
        val long = " " + "a".repeat(Plan.MAX_TITLE + 10) + " "
        val restored = BackupPlans.fromBackup(listOf(Backup.Plan(long, "2026-12-06T09:00", "2026-12-06T10:00")), from).single()
        assertEquals("a".repeat(Plan.MAX_TITLE), restored.title)
    }
}
