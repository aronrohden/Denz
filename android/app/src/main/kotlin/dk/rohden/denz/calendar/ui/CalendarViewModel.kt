package dk.rohden.denz.calendar.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.device.CalendarViewPreference
import dk.rohden.denz.data.device.DevicePreferencesRepository
import dk.rohden.denz.data.schedule.DEFAULT_SCHEDULE_HORIZON_DAYS
import dk.rohden.denz.data.schedule.MAX_SCHEDULE_HORIZON_DAYS
import dk.rohden.denz.data.schedule.NoWorkoutLogging
import dk.rohden.denz.data.schedule.ScheduleRecoveryAdapter
import dk.rohden.denz.data.schedule.ScheduleRecoveryState
import dk.rohden.denz.data.schedule.ScheduleSnapshot
import dk.rohden.denz.data.schedule.ScheduleSource
import dk.rohden.denz.data.schedule.WorkoutLogDestination
import dk.rohden.denz.data.schedule.WorkoutLoggingBridge
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.schedule.Performed
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.domain.schedule.ProjectionEntry
import dk.rohden.denz.domain.schedule.ScheduleIntent
import dk.rohden.denz.domain.schedule.ScheduleIntents
import dk.rohden.denz.domain.schedule.ScheduleScope
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.recovery.ui.ExecutionRecoveryPillMapper
import dk.rohden.denz.recovery.ui.RecoveryPillModel
import dk.rohden.denz.schedule.ui.DayOrdered
import dk.rohden.denz.schedule.ui.MissedPromptModel
import dk.rohden.denz.schedule.ui.ScheduleActionReceipt
import dk.rohden.denz.schedule.ui.ScheduleActions
import dk.rohden.denz.schedule.ui.scheduleDayOrder
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject

enum class CalendarViewMode {
    MONTH,
    LIST,
}

@Immutable
data class CalendarUiState(
    /** False until the first projection has arrived; until then an empty calendar means nothing. */
    val loaded: Boolean = false,
    val today: LocalDate? = null,
    val hasActivePrograms: Boolean = false,
    val hasPerformedSessions: Boolean = false,
    val agenda: List<CalendarAgendaRow> = emptyList(),
    /** Null until the stored choice has been read. */
    val viewMode: CalendarViewMode? = CalendarViewMode.MONTH,
    val visibleMonth: YearMonth? = null,
    val monthModels: List<CalendarMonthModel> = emptyList(),
    val missedPrompts: List<MissedPromptModel> = emptyList(),
    val undoPrompt: UndoPrompt? = null,
)

sealed interface CalendarAgendaRow {
    val stableKey: String

    data class Day(
        val date: LocalDate,
        val sessions: List<CalendarSessionRow>,
    ) : CalendarAgendaRow {
        override val stableKey = "day-${date.toEpochDay()}"
    }

    data class WeekHeader(
        val weekStart: LocalDate,
    ) : CalendarAgendaRow {
        override val stableKey = "week-${weekStart.toEpochDay()}"
    }

    data class RestRun(
        val from: LocalDate,
        val through: LocalDate,
    ) : CalendarAgendaRow {
        override val stableKey = "rest-${from.toEpochDay()}-${through.toEpochDay()}"
    }
}

@Immutable
data class CalendarSessionRow(
    val occurrenceKey: String,
    val programId: String,
    val date: LocalDate,
    /** Null for the "Other" row. */
    override val programName: String?,
    /** Null when the session or log has no name. */
    val sessionName: String?,
    override val timeOfDayMinutes: Int?,
    val status: SessionStatus,
    val logId: String?,
    val phaseName: String?,
    val dayNumber: Int?,
    val dayCount: Int?,
    override val planOrder: Int,
    override val programStartDay: LocalDate,
    val occurrence: dk.rohden.denz.domain.schedule.OccurrenceKey? = null,
    val recoveryWarning: RecoveryPillModel? = null,
    /** Null for a log outside the schedule, which is just a workout when it has no name. */
    val sessionNumber: Int? = null,
    val phaseNumber: Int? = null,
) : DayOrdered

@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
class CalendarViewModel
    @Inject
    constructor(
        schedules: ScheduleSource,
        private val devicePreferences: DevicePreferencesRepository,
        @DefaultDispatcher dispatcher: CoroutineDispatcher,
        private val workoutLogging: WorkoutLoggingBridge = NoWorkoutLogging(),
        private val scheduleActions: ScheduleActions? = null,
        scheduleRecoveryAdapter: ScheduleRecoveryAdapter? = null,
        clock: Clock,
    ) : ViewModel() {
        private val loadingState =
            LocalDate.now(clock).let {
                CalendarUiState(today = it, visibleMonth = YearMonth.from(it), viewMode = null)
            }
        private val horizonDays = MutableStateFlow(DEFAULT_SCHEDULE_HORIZON_DAYS)
        private val firstDayOfWeek = MutableStateFlow(DayOfWeek.MONDAY)
        private val requestedMonth = MutableStateFlow<YearMonth?>(null)
        private val selectedViewMode = MutableStateFlow<CalendarViewMode?>(null)
        private val monthModelCache = CalendarMonthModelCache()
        private val performedInCalendarRange =
            workoutLogging
                .observePerformedInRange(LocalDate.MIN.toEpochDay(), LocalDate.MAX.toEpochDay())
                .distinctUntilChanged()
        private val latestSchedule = MutableStateFlow<ScheduleSnapshot?>(null)
        private val recoveryState =
            (
                scheduleRecoveryAdapter?.observeWarnings(latestSchedule.filterNotNull())
                    ?: kotlinx.coroutines.flow.flowOf(ScheduleRecoveryState())
            ).stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                ScheduleRecoveryState(),
            )
        private val scheduleAndUndoPrompt =
            combine(
                combine(horizonDays.flatMapLatest { schedules.observeProjections(it) }, performedInCalendarRange) {
                    snapshot,
                    performed,
                    ->
                    snapshot.copy(performed = performed)
                }.onEach { latestSchedule.value = it },
                scheduleActions?.undoPrompt ?: kotlinx.coroutines.flow.flowOf(null),
            ) { snapshot, undoPrompt -> snapshot to undoPrompt }
        private val screenInputs =
            combine(scheduleAndUndoPrompt, recoveryState) { (snapshot, undoPrompt), recovery ->
                Triple(snapshot, undoPrompt, recovery)
            }

        val uiState: StateFlow<CalendarUiState> =
            combine(
                // The stored view mode is shown before the first projection has arrived.
                screenInputs
                    .map<_, Triple<ScheduleSnapshot, UndoPrompt?, ScheduleRecoveryState>?> { it }
                    // Not when resubscribing, which would replace the loaded calendar with the placeholder.
                    .onStart { if (latestSchedule.value == null) emit(null) },
                firstDayOfWeek,
                devicePreferences.observe(),
                requestedMonth,
                selectedViewMode,
            ) { inputs, firstDay, preferences, month, selectedMode ->
                if (inputs == null) {
                    return@combine loadingState.copy(
                        viewMode = selectedMode ?: preferences.calendarView.toCalendarViewMode(),
                        visibleMonth = month ?: loadingState.visibleMonth,
                    )
                }
                val (snapshot, undoPrompt, recovery) = inputs
                snapshot
                    .toCalendarUiState(
                        firstDayOfWeek = firstDay,
                        viewPreference = preferences.calendarView,
                        viewModeOverride = selectedMode,
                        requestedMonth = month,
                        monthModelCache = monthModelCache,
                        recoveryState = recovery,
                    ).copy(undoPrompt = undoPrompt)
            }.flowOn(dispatcher)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), loadingState)

        fun logDestination(logId: String): WorkoutLogDestination? = workoutLogging.logDestination(logId)

        fun applyScheduleIntent(
            programId: String,
            intent: ScheduleIntent,
        ): ScheduleActionReceipt? {
            val snapshot = latestSchedule.value
            val projection = snapshot?.projections?.firstOrNull { it.programId == programId }
            return if (snapshot != null && projection != null) {
                scheduleActions?.apply(projection, intent, snapshot.today.date)
            } else {
                null
            }
        }

        fun scheduleScopes(
            programId: String,
            occurrence: dk.rohden.denz.domain.schedule.OccurrenceKey,
            push: Boolean,
        ): List<ScheduleScope> {
            val snapshot = latestSchedule.value
            val projection = snapshot?.projections?.firstOrNull { it.programId == programId }
            return if (snapshot == null || projection == null) {
                emptyList()
            } else if (push) {
                ScheduleIntents.pushScopes(projection, occurrence, snapshot.today.date)
            } else {
                ScheduleIntents.skipScopes(projection, occurrence)
            }
        }

        fun undoScheduleAction(promptId: Long) {
            scheduleActions?.undo(promptId)
        }

        fun dismissSchedulePrompt(promptId: Long) {
            scheduleActions?.dismiss(promptId)
        }

        fun useFirstDayOfWeek(day: DayOfWeek) {
            firstDayOfWeek.value = day
        }

        internal fun setViewMode(mode: CalendarViewMode) {
            selectedViewMode.value = mode
            viewModelScope.launch {
                devicePreferences.setCalendarView(mode.preference)
            }
        }

        fun showMonth(month: YearMonth) {
            requestedMonth.value = month
            latestSchedule.value?.let { extendHorizonToShow(month, it.today.date) }
        }

        private fun extendHorizonToShow(
            month: YearMonth,
            today: LocalDate,
        ) {
            // The pager also builds the next month, whose grid runs up to two weeks into the one after it.
            val needed = ChronoUnit.DAYS.between(today, month.plusMonths(2).atDay(GRID_DAYS_INTO_FOLLOWING_MONTH))
            horizonDays.update { current ->
                if (needed <=
                    current
                ) {
                    current
                } else {
                    (needed + HORIZON_EXTENSION_DAYS).coerceAtMost(MAX_SCHEDULE_HORIZON_DAYS)
                }
            }
        }

        fun showToday() {
            uiState.value.today?.let { requestedMonth.value = YearMonth.from(it) }
        }

        fun extendHorizon() {
            horizonDays.update { (it + HORIZON_EXTENSION_DAYS).coerceAtMost(MAX_SCHEDULE_HORIZON_DAYS) }
        }

        private val CalendarViewMode.preference: CalendarViewPreference
            get() =
                when (this) {
                    CalendarViewMode.MONTH -> CalendarViewPreference.MONTH
                    CalendarViewMode.LIST -> CalendarViewPreference.LIST
                }

        private companion object {
            const val STOP_TIMEOUT_MILLIS = 5_000L
            const val HORIZON_EXTENSION_DAYS = 365L
            const val GRID_DAYS_INTO_FOLLOWING_MONTH = 14
        }
    }

internal fun ScheduleSnapshot.toCalendarUiState(
    firstDayOfWeek: DayOfWeek,
    viewPreference: CalendarViewPreference = CalendarViewPreference.MONTH,
    viewModeOverride: CalendarViewMode? = null,
    requestedMonth: YearMonth? = null,
    monthModelCache: CalendarMonthModelCache = CalendarMonthModelCache(),
    recoveryState: ScheduleRecoveryState = ScheduleRecoveryState(),
): CalendarUiState {
    val calendarRows = calendarSessionRows(recoveryState)
    val sessionsByDate = calendarRows.groupBy(CalendarSessionRow::date)
    // The same days as the month shows as rest, also those a moved session left without an entry.
    val restDates =
        projections
            .flatMapTo(mutableSetOf()) { it.coveredDates() }
            .filterNot { it in sessionsByDate }
    val visibleMonth = requestedMonth ?: YearMonth.from(today.date)
    val missedPrompts =
        projections
            .mapNotNull { projection ->
                val missed = projection.pendingMissed
                val earliest = missed.firstOrNull() ?: return@mapNotNull null
                val pushScopes = ScheduleIntents.pushScopes(projection, earliest.occurrence, today.date)
                MissedPromptModel(
                    programId = projection.programId,
                    programName = projection.programName,
                    missedCount = missed.size,
                    earliestDate = earliest.date,
                    pushOccurrence = earliest.occurrence.takeIf { pushScopes.isNotEmpty() },
                    pushScopes = pushScopes,
                )
            }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.programName })
    return CalendarUiState(
        loaded = true,
        today = today.date,
        hasActivePrograms = projections.isNotEmpty(),
        hasPerformedSessions = calendarRows.any { it.status == SessionStatus.DONE },
        agenda = agendaRows(sessionsByDate, restDates, firstDayOfWeek),
        viewMode = viewModeOverride ?: viewPreference.toCalendarViewMode(),
        visibleMonth = visibleMonth,
        monthModels = monthModelCache.visibleModels(this, visibleMonth, firstDayOfWeek, calendarRows),
        missedPrompts = missedPrompts,
    )
}

internal const val OTHER_PROGRAM_ROW_ID = "__calendar_other__"

internal fun ScheduleSnapshot.calendarSessionRows(
    recoveryState: ScheduleRecoveryState = ScheduleRecoveryState(),
): List<CalendarSessionRow> {
    val activePrograms = projections.associateBy(Projection::programId)
    val projectedOccurrences = projections.flatMap { it.sessions }.mapTo(mutableSetOf()) { it.occurrence }
    val validPerformed =
        performed
            .distinctBy(Performed::logId)
            .mapNotNull { record ->
                runCatching { record.startedAt.atZone(ZoneId.of(record.zoneId)).toLocalDate() }
                    .getOrNull()
                    ?.let { DatedPerformed(record, it) }
            }
    val performedByOccurrence =
        validPerformed
            .mapNotNull { record -> record.performed.occurrence?.let { it to record } }
            .toMap()
    val representedLogIds = mutableSetOf<String>()
    val projectedRows =
        projections.flatMap { projection ->
            projection.sessions.map { session ->
                val logged = performedByOccurrence[session.occurrence]
                if (logged != null) representedLogIds += logged.performed.logId
                val warnings = recoveryState.warningsByOccurrence[session.occurrence].orEmpty()
                val recoveryWarning =
                    ExecutionRecoveryPillMapper.map(session, warnings, recoveryState.inputs)
                session.toRow(projection, logged, recoveryWarning)
            }
        }
    val outsideRows =
        validPerformed
            .filter { it.performed.logId !in representedLogIds && it.performed.occurrence !in projectedOccurrences }
            .sortedWith(compareBy<DatedPerformed> { it.date }.thenBy { it.performed.startedAt })
            .mapIndexed { index, logged ->
                val record = logged.performed
                val activeProgram = activePrograms[record.programId]
                CalendarSessionRow(
                    occurrenceKey = record.performedRowKey(),
                    programId = activeProgram?.programId ?: OTHER_PROGRAM_ROW_ID,
                    date = logged.date,
                    programName = activeProgram?.programName,
                    sessionName = record.displayName.ifBlank { null },
                    timeOfDayMinutes = null,
                    status = SessionStatus.DONE,
                    logId = record.logId,
                    phaseName = null,
                    dayNumber = null,
                    dayCount = null,
                    planOrder = Int.MAX_VALUE - validPerformed.size + index,
                    programStartDay = activeProgram?.run?.startDay ?: logged.date,
                )
            }
    return projectedRows + outsideRows
}

private data class DatedPerformed(
    val performed: Performed,
    val date: LocalDate,
)

internal fun ProjectionEntry.Session.toRow(projection: Projection): CalendarSessionRow = toRow(projection, null)

private fun ProjectionEntry.Session.toRow(
    projection: Projection,
    logged: DatedPerformed?,
    recoveryWarning: RecoveryPillModel? = null,
) = CalendarSessionRow(
    occurrenceKey =
        logged?.performed?.performedRowKey()
            ?: listOf(
                occurrence.runId,
                occurrence.slot.phaseId,
                occurrence.slot.iteration,
                occurrence.slot.dayId,
                sessionId,
            ).joinToString(":"),
    programId = programId,
    date = logged?.date ?: date,
    programName = logged?.performed?.programName?.ifBlank { projection.programName } ?: projection.programName,
    sessionName = logged?.performed?.displayName?.ifBlank { name } ?: name,
    timeOfDayMinutes = timeOfDayMinutes,
    status = status,
    logId = logged?.performed?.logId,
    phaseName = position.phaseName,
    phaseNumber = position.phaseNumber,
    sessionNumber = sessionNumber,
    dayNumber = position.dayNumber,
    dayCount = position.dayCount,
    planOrder = planOrder,
    programStartDay = projection.run.startDay,
    occurrence = occurrence,
    recoveryWarning = recoveryWarning,
)

private fun Performed.performedRowKey(): String =
    occurrence?.let { key ->
        listOf(key.runId, key.slot.phaseId, key.slot.iteration, key.slot.dayId, key.sessionId).joinToString(":")
    } ?: "log:$logId"

private fun Projection.coveredDates(): Sequence<LocalDate> {
    val last = endDate ?: calculatedThrough ?: entries.maxOfOrNull { it.date } ?: return emptySequence()
    return generateSequence(startDate) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }.filter(::covers)
}

private fun agendaRows(
    sessionsByDate: Map<LocalDate, List<CalendarSessionRow>>,
    restDates: List<LocalDate>,
    firstDayOfWeek: DayOfWeek,
): List<CalendarAgendaRow> {
    val rows = mutableListOf<CalendarAgendaRow>()
    val toWeekStart = TemporalAdjusters.previousOrSame(firstDayOfWeek)
    var currentWeek: LocalDate? = null
    (sessionsByDate.keys + restDates).sorted().forEach { date ->
        val weekStart = date.with(toWeekStart)
        if (weekStart != currentWeek) {
            rows += CalendarAgendaRow.WeekHeader(weekStart)
            currentWeek = weekStart
        }
        val daySessions = sessionsByDate[date]
        if (!daySessions.isNullOrEmpty()) {
            rows += CalendarAgendaRow.Day(date, daySessions.sortedWith(scheduleDayOrder))
        } else {
            val previous = rows.lastOrNull() as? CalendarAgendaRow.RestRun
            if (previous != null && previous.through.plusDays(1) == date &&
                previous.through.with(toWeekStart) == weekStart
            ) {
                rows[rows.lastIndex] = previous.copy(through = date)
            } else {
                rows += CalendarAgendaRow.RestRun(date, date)
            }
        }
    }
    return rows
}

private fun CalendarViewPreference.toCalendarViewMode(): CalendarViewMode =
    when (this) {
        CalendarViewPreference.MONTH -> CalendarViewMode.MONTH
        CalendarViewPreference.LIST -> CalendarViewMode.LIST
    }
