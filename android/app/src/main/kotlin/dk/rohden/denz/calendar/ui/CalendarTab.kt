// Calendar is a tab hosted by PlanScreen, not a separate top-level screen.
package dk.rohden.denz.calendar.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.data.schedule.WorkoutLogDestination
import dk.rohden.denz.designsystem.DetailPopup
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.PillDetail
import dk.rohden.denz.designsystem.ShowBarsAtContentTop
import dk.rohden.denz.designsystem.cappedContentWidth
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.ScheduleIntent
import dk.rohden.denz.domain.schedule.ScheduleScope
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.recovery.ui.RecoveryWarningPill
import dk.rohden.denz.schedule.ui.MissedPrompt
import dk.rohden.denz.schedule.ui.MissedSessionSheet
import dk.rohden.denz.schedule.ui.PushScopeSheet
import dk.rohden.denz.schedule.ui.ScheduleStatus
import dk.rohden.denz.schedule.ui.ScheduleStatusIcon
import dk.rohden.denz.schedule.ui.asScheduleStatus
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

@Composable
fun CalendarRoute(
    viewModel: CalendarViewModel,
    contentPadding: PaddingValues,
    onGoToPrograms: () -> Unit,
    modifier: Modifier = Modifier,
    onSessionSelect: (CalendarSessionRow) -> Unit = {},
    onOpenWorkoutLog: ((WorkoutLogDestination) -> Unit)? = null,
) {
    val regional = LocalRegionalSettings.current
    LaunchedEffect(viewModel, regional.firstDayOfWeek) {
        viewModel.useFirstDayOfWeek(regional.firstDayOfWeek)
    }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val interactions =
        remember(viewModel) {
            CalendarInteractionState(
                getScheduleScopes = viewModel::scheduleScopes,
                applyIntent = viewModel::applyScheduleIntent,
                logDestination = viewModel::logDestination,
            )
        }
    val loadingGrid =
        remember(state.loaded, state.visibleMonth, state.today, regional.firstDayOfWeek) {
            state.visibleMonth
                ?.takeUnless { state.loaded }
                ?.let { listOf(emptyMonthModel(it, regional.firstDayOfWeek, state.today)) }
        }
    CalendarContent(
        state = loadingGrid?.let { state.copy(monthModels = it) } ?: state,
        contentPadding = contentPadding,
        onGoToPrograms = onGoToPrograms,
        onViewModeSelect = viewModel::setViewMode,
        onMonthSelect = viewModel::showMonth,
        onShowToday = viewModel::showToday,
        onExtendHorizon = viewModel::extendHorizon,
        onSessionSelect = { session ->
            interactions.selectSession(session, onSessionSelect, onOpenWorkoutLog)
        },
        onMissedPush = { programId, occurrence ->
            interactions.requestScope(programId, occurrence, push = true)
        },
        onSkipPendingMisses = { programId ->
            viewModel.applyScheduleIntent(programId, ScheduleIntent.SkipPendingMissed)
        },
        onPickUpTheSlack = { programId ->
            viewModel.applyScheduleIntent(programId, ScheduleIntent.PickUpTheSlack)
        },
        onRestSelect = { from, through ->
            interactions.showRest(from, through)
        },
        modifier = modifier,
    )
    CalendarOverlays(interactions)
}

@Composable
internal fun AgendaList(
    state: CalendarUiState,
    contentPadding: PaddingValues,
    onExtendHorizon: () -> Unit,
    onSessionSelect: (CalendarSessionRow) -> Unit,
    onRestSelect: (LocalDate, LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val todayIndex = state.agenda.todayIndex(state.today)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = todayIndex)
    var positionedOnToday by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(todayIndex, state.agenda.isNotEmpty()) {
        if (!positionedOnToday && state.agenda.isNotEmpty()) {
            listState.scrollToItem(todayIndex)
            positionedOnToday = true
        }
    }
    val regional = LocalRegionalSettings.current
    val datePattern = remember(regional.locale) { DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", regional.locale) }
    val shortDatePattern = remember(regional.locale) { DateTimeFormatter.ofPattern("d MMM", regional.locale) }
    val timePattern =
        remember(regional.locale, regional.timePattern) {
            DateTimeFormatter.ofPattern(regional.timePattern, regional.locale)
        }
    ShowBarsAtContentTop(listState)
    HorizonExtensionEffect(listState, onExtendHorizon, state.agenda)
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        state = listState,
        contentPadding = contentPadding,
    ) {
        items(state.agenda, key = CalendarAgendaRow::stableKey, contentType = { it::class.simpleName }) { row ->
            when (row) {
                is CalendarAgendaRow.Day -> {
                    AgendaDay(row, datePattern, timePattern, onSessionSelect)
                }

                is CalendarAgendaRow.RestRun -> {
                    AgendaRestRun(row, datePattern, shortDatePattern) {
                        onRestSelect(row.from, row.through)
                    }
                }

                is CalendarAgendaRow.WeekHeader -> {
                    AgendaWeekHeader(row, shortDatePattern)
                }
            }
        }
    }
}

@Composable
private fun HorizonExtensionEffect(
    listState: LazyListState,
    onExtendHorizon: () -> Unit,
    agenda: List<CalendarAgendaRow>,
) {
    val extendHorizon by rememberUpdatedState(onExtendHorizon)
    LaunchedEffect(listState, agenda) {
        snapshotFlow {
            val lastVisibleIndex =
                listState.layoutInfo.visibleItemsInfo
                    .lastOrNull()
                    ?.index ?: return@snapshotFlow false
            val visibleDate = agenda.getOrNull(lastVisibleIndex)?.lastScheduleDate ?: return@snapshotFlow false
            val endDate =
                agenda.mapNotNull(CalendarAgendaRow::lastScheduleDate).lastOrNull() ?: return@snapshotFlow false
            visibleDate >= endDate.minusDays(HORIZON_PREFETCH_DAYS)
        }.distinctUntilChanged().collect { nearEnd ->
            if (nearEnd) extendHorizon()
        }
    }
}

@Composable
private fun AgendaDay(
    row: CalendarAgendaRow.Day,
    datePattern: DateTimeFormatter,
    timePattern: DateTimeFormatter,
    onSessionSelect: (CalendarSessionRow) -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .wrapContentWidth(
                Alignment.CenterHorizontally,
            ).cappedContentWidth()
            .padding(horizontal = 24.dp, vertical = 12.dp),
    ) {
        Text(
            row.date.format(datePattern),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        row.sessions.forEach { session ->
            AgendaSession(session, timePattern) { onSessionSelect(session) }
        }
    }
}

@Composable
private fun AgendaRestRun(
    row: CalendarAgendaRow.RestRun,
    datePattern: DateTimeFormatter,
    shortDatePattern: DateTimeFormatter,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .wrapContentWidth(Alignment.CenterHorizontally)
            .cappedContentWidth()
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ScheduleStatusIcon(ScheduleStatus.REST, Modifier.padding(end = 8.dp), contentDescription = null)
        Text(
            text =
                if (row.from == row.through) {
                    stringResource(R.string.calendar_rest_day, row.from.format(datePattern))
                } else {
                    stringResource(
                        R.string.calendar_rest_run,
                        row.from.format(shortDatePattern),
                        row.through.format(shortDatePattern),
                    )
                },
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AgendaWeekHeader(
    row: CalendarAgendaRow.WeekHeader,
    shortDatePattern: DateTimeFormatter,
) {
    Text(
        stringResource(R.string.calendar_week_of, row.weekStart.format(shortDatePattern)),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier =
            Modifier
                .fillMaxWidth()
                .wrapContentWidth(Alignment.CenterHorizontally)
                .cappedContentWidth()
                .padding(horizontal = 24.dp, vertical = 8.dp),
    )
}

@Composable
private fun AgendaSession(
    session: CalendarSessionRow,
    timePattern: DateTimeFormatter,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(top = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(
                    R.string.calendar_session_heading,
                    calendarProgramName(session.programName),
                    session.displayName(),
                ),
                style = MaterialTheme.typography.bodyLarge,
            )
            val phase = session.phaseLabel()
            if (phase != null && session.dayNumber != null && session.dayCount != null) {
                Text(
                    stringResource(R.string.calendar_phase_day, phase, session.dayNumber, session.dayCount),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            session.recoveryWarning?.let { warning ->
                RecoveryWarningPill(warning, Modifier.padding(top = 4.dp))
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            session.timeOfDayMinutes?.let { minutes ->
                Text(
                    LocalTime.of(minutes / MINUTES_PER_HOUR, minutes % MINUTES_PER_HOUR).format(timePattern),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                ScheduleStatusIcon(
                    session.status.asScheduleStatus(),
                    Modifier.padding(end = 4.dp),
                    contentDescription = null,
                )
                Text(
                    stringResource(session.status.stringResource),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private val SessionStatus.stringResource: Int
    get() =
        when (this) {
            SessionStatus.DONE -> R.string.calendar_status_done
            SessionStatus.MISSED -> R.string.calendar_status_missed
            SessionStatus.SKIPPED -> R.string.calendar_status_skipped
            SessionStatus.TODAY -> R.string.calendar_status_today
            SessionStatus.PLANNED -> R.string.calendar_status_planned
        }

/** The first day or rest run that reaches today or later; the newest history when there is none. */
private fun List<CalendarAgendaRow>.todayIndex(today: LocalDate?): Int {
    if (today == null) return 0
    val upcoming =
        indexOfFirst { it !is CalendarAgendaRow.WeekHeader && it.lastScheduleDate?.isBefore(today) == false }
    return if (upcoming >= 0) upcoming else lastIndex.coerceAtLeast(0)
}

private val CalendarAgendaRow.lastScheduleDate: LocalDate?
    get() =
        when (this) {
            is CalendarAgendaRow.Day -> date
            is CalendarAgendaRow.RestRun -> through
            is CalendarAgendaRow.WeekHeader -> weekStart
        }

private const val HORIZON_PREFETCH_DAYS = 60L
private const val MINUTES_PER_HOUR = 60
