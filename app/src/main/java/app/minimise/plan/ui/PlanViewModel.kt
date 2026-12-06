package app.minimise.plan.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.minimise.core.time.DayBoundary
import app.minimise.core.time.DayStartSource
import app.minimise.core.time.TimeSource
import app.minimise.plan.domain.Plan
import app.minimise.plan.domain.PlanDay
import app.minimise.plan.domain.PlanRepository
import app.minimise.plan.domain.PlanRow
import app.minimise.plan.domain.PlanRows
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A plan being written or changed in the dialog. [id] is 0 for a new one. */
data class PlanDraft(val id: Long = 0, val title: String = "", val start: LocalDateTime, val end: LocalDateTime) {
    val isNew: Boolean get() = id == 0L
    val canSave: Boolean get() = title.isNotBlank()
    val minutes: Long get() = Duration.between(start, end).toMinutes()

    /** The same start, [minutes] long. */
    fun lasting(minutes: Long): PlanDraft = copy(end = start.plusMinutes(minutes))

    /**
     * The whole plan moved so it starts at the next five minutes ([later]) or the five before: the end
     * moves with the start, so the length stays.
     */
    fun nudged(later: Boolean): PlanDraft {
        val minute = start.truncatedTo(ChronoUnit.MINUTES)
        val past = (minute.minute % STEP).toLong()
        val moved = when {
            later -> minute.plusMinutes(STEP - past)
            past == 0L && start == minute -> minute.minusMinutes(STEP.toLong())
            else -> minute.minusMinutes(past)
        }
        return copy(start = moved, end = moved.plus(Duration.between(start, end)))
    }

    companion object {
        /** The lengths the dialog sets with one tap, in minutes. */
        val LENGTHS: List<Long> = listOf(10, 15, 30, 60, 120, 180)

        /** How far − and + move a plan, in minutes. */
        const val STEP = 5
    }
}

/**
 * @property day null until the first load.
 * @property today the current day, for naming [day] "Today", "Tomorrow" or "Yesterday".
 * @property rows [day] as the screen shows it: plans to scale, free time folded.
 */
data class PlanUiState(
    val day: PlanDay? = null,
    val today: LocalDate? = null,
    val rows: List<PlanRow> = emptyList(),
    val now: LocalDateTime? = null,
    val draft: PlanDraft? = null,
) {
    val isToday: Boolean get() = day != null && day.date == today
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PlanViewModel @Inject constructor(
    private val repository: PlanRepository,
    private val dayBoundary: DayBoundary,
    private val dayStart: DayStartSource,
    private val timeSource: TimeSource,
) : ViewModel() {
    private val day = MutableStateFlow(PlanDay(dayBoundary.today(), dayStart.dayStart()))
    private val draft = MutableStateFlow<PlanDraft?>(null)

    private val dayPlans = day.flatMapLatest { shown -> repository.observeOverlapping(shown.from, shown.until).map { shown to it } }

    val uiState: StateFlow<PlanUiState> = combine(dayPlans, minuteTicks(timeSource), draft) { (shown, plans), now, draft ->
        PlanUiState(day = shown, today = dayBoundary.today(), rows = PlanRows.of(shown, plans), now = now, draft = draft)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlanUiState())

    fun onPreviousDay() = day.update { it.previous() }

    fun onNextDay() = day.update { it.next() }

    fun onToday() {
        day.value = PlanDay(dayBoundary.today(), dayStart.dayStart())
    }

    /** A new plan, an hour long, from a tap on the empty space between plans. */
    fun onAddAt(start: LocalDateTime) {
        draft.value = PlanDraft(start = start, end = start.plusMinutes(DEFAULT_MINUTES))
    }

    /** A new plan in a stretch of free time, starting where [PlanRows.startFor] says. */
    fun onFreeTapped(row: PlanRow.Free) {
        val state = uiState.value
        val day = state.day ?: return
        onAddAt(PlanRows.startFor(row, day, state.now))
    }

    fun onPlanTapped(plan: Plan) {
        draft.value = PlanDraft(id = plan.id, title = plan.title, start = plan.start, end = plan.end)
    }

    fun onTitleChange(title: String) = draft.update { it?.copy(title = title.replace(LINE_BREAKS, " ").take(Plan.MAX_TITLE)) }

    /** Moves the start within the plan's own day, keeping its length. */
    fun onStartPicked(time: LocalTime) = draft.update { current ->
        current ?: return@update null
        val length = Duration.between(current.start, current.end)
        val start = PlanDay.of(current.start, dayStart.dayStart()).at(time)
        current.copy(start = start, end = start.plus(length))
    }

    fun onEndPicked(time: LocalTime) = draft.update { it?.copy(end = PlanDay.endAfter(it.start, time)) }

    fun onLengthPicked(minutes: Long) = draft.update { it?.lasting(minutes) }

    /** − and + beside the start: the plan five minutes earlier or later, keeping its length. */
    fun onStartNudged(later: Boolean) = draft.update { it?.nudged(later) }

    fun onSave() {
        val current = draft.value?.takeIf { it.canSave } ?: return
        draft.value = null
        viewModelScope.launch { repository.save(Plan(id = current.id, title = current.title.trim(), start = current.start, end = current.end)) }
    }

    /** A new plan at the same times as [plan], to sit beside it. */
    fun onAddAlongside(plan: Plan) {
        draft.value = PlanDraft(start = plan.start, end = plan.end)
    }

    /** From the dialog: a new plan at the times it shows, in place of the one open. */
    fun onAddAlongsideDraft() = draft.update { current -> current?.let { PlanDraft(start = it.start, end = it.end) } }

    fun onDelete() {
        val current = draft.value ?: return
        draft.value = null
        if (!current.isNew) viewModelScope.launch { repository.delete(current.id) }
    }

    fun onDismissDraft() {
        draft.value = null
    }

    private companion object {
        const val DEFAULT_MINUTES = 60L
        val LINE_BREAKS = Regex("\\s*[\\r\\n]+\\s*")
    }
}
