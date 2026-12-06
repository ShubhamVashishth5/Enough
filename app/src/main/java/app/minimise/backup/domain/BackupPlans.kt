package app.minimise.backup.domain

import app.minimise.core.time.DayBoundary
import app.minimise.core.time.TimeSource
import app.minimise.plan.domain.Plan
import java.time.LocalDateTime

/**
 * Plans in a backup: the ones still to come, from the start of the day the file is made, as the planner
 * shows that day. Past plans stay out, as the planner keeps no record.
 */
object BackupPlans {
    /** The start of today, in wall-clock time: plans ending after it go in, and come back out. */
    fun from(dayBoundary: DayBoundary, timeSource: TimeSource): LocalDateTime =
        dayBoundary.startOf(dayBoundary.today()).atZone(timeSource.zone()).toLocalDateTime()

    /** In time order, so two files of the same plans read the same. */
    fun toBackup(plans: List<Plan>): List<Backup.Plan> =
        plans.sortedWith(compareBy<Plan> { it.start }.thenBy { it.end }.thenBy { it.title })
            .map { Backup.Plan(title = it.title, start = it.start.toString(), end = it.end.toString()) }

    /**
     * The file's plans worth adding: with a title and times that read, ending after their start and after
     * [from]. A file from an old phone can have plans that are over by the time it's restored.
     */
    fun fromBackup(items: List<Backup.Plan>, from: LocalDateTime): List<Plan> = items.mapNotNull { item ->
        val start = runCatching { LocalDateTime.parse(item.start) }.getOrNull() ?: return@mapNotNull null
        val end = runCatching { LocalDateTime.parse(item.end) }.getOrNull() ?: return@mapNotNull null
        val title = item.title.trim().take(Plan.MAX_TITLE)
        if (title.isEmpty() || end <= start || end <= from) null else Plan(title = title, start = start, end = end)
    }
}
