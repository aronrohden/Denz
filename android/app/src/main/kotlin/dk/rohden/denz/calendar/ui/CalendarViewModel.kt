package dk.rohden.denz.calendar.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.device.CalendarViewPreference
import dk.rohden.denz.data.device.DevicePreferencesRepository
import dk.rohden.denz.data.schedule.DEFAULT_SCHEDULE_HORIZON_DAYS
import dk.rohden.denz.data.schedule.ScheduleSnapshot
import dk.rohden.denz.data.schedule.ScheduleSource
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.domain.schedule.ProjectionEntry
import dk.rohden.denz.domain.schedule.SessionStatus
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject

internal enum class CalendarViewMode {
    MONTH,
    LIST,
}

@Immutable
internal data class CalendarUiState(
    val today: LocalDate? = null,
    val hasActivePrograms: Boolean = false,
    val agenda: List<CalendarAgendaRow> = emptyList(),
    val viewMode: CalendarViewMode = CalendarViewMode.MONTH,
    val visibleMonth: YearMonth? = null,
    val monthModels: List<CalendarMonthModel> = emptyList(),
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
    val date: LocalDate,
    val programName: String,
    val sessionName: String,
    val timeOfDayMinutes: Int?,
    val status: SessionStatus,
    val phaseName: String,
    val dayNumber: Int,
    val dayCount: Int,
    val planOrder: Int,
    val programStartDay: LocalDate,
)

@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
class CalendarViewModel
    @Inject
    constructor(
        schedules: ScheduleSource,
        private val devicePreferences: DevicePreferencesRepository,
        @DefaultDispatcher dispatcher: CoroutineDispatcher,
    ) : ViewModel() {
        private val horizonDays = MutableStateFlow(DEFAULT_SCHEDULE_HORIZON_DAYS)
        private val firstDayOfWeek = MutableStateFlow(DayOfWeek.MONDAY)
        private val requestedMonth = MutableStateFlow<YearMonth?>(null)
        private val selectedViewMode = MutableStateFlow<CalendarViewMode?>(null)
        private val monthModelCache = CalendarMonthModelCache()

        internal val uiState: StateFlow<CalendarUiState> =
            combine(
                horizonDays.flatMapLatest { schedules.observeProjections(it) },
                firstDayOfWeek,
                devicePreferences.observe(),
                requestedMonth,
                selectedViewMode,
            ) { snapshot, firstDay, preferences, month, selectedMode ->
                snapshot.toCalendarUiState(
                    firstDayOfWeek = firstDay,
                    viewPreference = preferences.calendarView,
                    viewModeOverride = selectedMode,
                    requestedMonth = month,
                    monthModelCache = monthModelCache,
                )
            }.flowOn(dispatcher)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), CalendarUiState())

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
        }

        fun showToday() {
            uiState.value.today?.let { requestedMonth.value = YearMonth.from(it) }
        }

        fun extendHorizon() {
            horizonDays.update { (it + HORIZON_EXTENSION_DAYS).coerceAtMost(MAX_HORIZON_DAYS) }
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
            const val MAX_HORIZON_DAYS = 3_652L
        }
    }

internal fun ScheduleSnapshot.toCalendarUiState(
    firstDayOfWeek: DayOfWeek,
    viewPreference: CalendarViewPreference = CalendarViewPreference.MONTH,
    viewModeOverride: CalendarViewMode? = null,
    requestedMonth: YearMonth? = null,
    monthModelCache: CalendarMonthModelCache = CalendarMonthModelCache(),
): CalendarUiState {
    val sessionsByDate =
        projections
            .flatMap { projection -> projection.sessions.map { it.toRow(projection) } }
            .groupBy(CalendarSessionRow::date)
    val restDates =
        projections
            .flatMap { it.entries }
            .filterIsInstance<ProjectionEntry.Rest>()
            .mapTo(mutableSetOf()) { it.date }
            .filterNot { it in sessionsByDate }
    val visibleMonth = requestedMonth ?: YearMonth.from(today.date)
    return CalendarUiState(
        today = today.date,
        hasActivePrograms = projections.isNotEmpty(),
        agenda = agendaRows(sessionsByDate, restDates, firstDayOfWeek),
        viewMode = viewModeOverride ?: viewPreference.toCalendarViewMode(),
        visibleMonth = visibleMonth,
        monthModels = monthModelCache.visibleModels(this, visibleMonth, firstDayOfWeek),
    )
}

internal fun ProjectionEntry.Session.toRow(projection: Projection) =
    CalendarSessionRow(
        occurrenceKey =
            listOf(
                occurrence.runId,
                occurrence.slot.phaseId,
                occurrence.slot.iteration,
                occurrence.slot.dayId,
                sessionId,
            ).joinToString(":"),
        date = date,
        programName = projection.programName,
        sessionName = name,
        timeOfDayMinutes = timeOfDayMinutes,
        status = status,
        phaseName = position.phaseName,
        dayNumber = position.dayNumber,
        dayCount = position.dayCount,
        planOrder = planOrder,
        programStartDay = projection.run.startDay,
    )

private val dayOrder =
    compareBy<CalendarSessionRow> { it.timeOfDayMinutes == null }
        .thenBy { it.timeOfDayMinutes ?: Int.MAX_VALUE }
        .thenBy { it.programStartDay }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.programName }
        .thenBy { it.planOrder }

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
            rows += CalendarAgendaRow.Day(date, daySessions.sortedWith(dayOrder))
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
