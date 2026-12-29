package dk.rohden.denz.calendar.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.ShowBarsAtContentTop
import dk.rohden.denz.designsystem.cappedContentWidth
import dk.rohden.denz.domain.schedule.SessionStatus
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
) {
    val regional = LocalRegionalSettings.current
    LaunchedEffect(viewModel, regional.firstDayOfWeek) {
        viewModel.useFirstDayOfWeek(regional.firstDayOfWeek)
    }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    if (state.hasActivePrograms) {
        Column(modifier.fillMaxSize()) {
            CalendarViewPicker(
                selected = state.viewMode,
                onSelect = viewModel::setViewMode,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(bottom = contentPadding.calculateBottomPadding()),
            ) {
                when (state.viewMode) {
                    CalendarViewMode.MONTH -> {
                        MonthView(
                            state = state,
                            onMonthSelect = viewModel::showMonth,
                            onToday = viewModel::showToday,
                            onSessionSelect = onSessionSelect,
                        )
                    }

                    CalendarViewMode.LIST -> {
                        AgendaList(state, PaddingValues(bottom = 0.dp), viewModel::extendHorizon)
                    }
                }
            }
        }
    } else {
        CalendarEmptyState(contentPadding, onGoToPrograms, modifier)
    }
}

@Composable
private fun CalendarEmptyState(
    contentPadding: PaddingValues,
    onGoToPrograms: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxSize().padding(contentPadding).padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.calendar_empty_message), style = MaterialTheme.typography.titleMedium)
        Button(onClick = onGoToPrograms, modifier = Modifier.padding(top = 16.dp)) {
            Text(stringResource(R.string.calendar_go_to_programs))
        }
    }
}

@Composable
internal fun AgendaList(
    state: CalendarUiState,
    contentPadding: PaddingValues,
    onExtendHorizon: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val todayIndex = state.agenda.indexOfFirst { row -> row.includes(state.today) }.coerceAtLeast(0)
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
                is CalendarAgendaRow.Day -> AgendaDay(row, datePattern, timePattern)
                is CalendarAgendaRow.RestRun -> AgendaRestRun(row, datePattern, shortDatePattern)
                is CalendarAgendaRow.WeekHeader -> AgendaWeekHeader(row, shortDatePattern)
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
            AgendaSession(session, timePattern)
        }
    }
}

@Composable
private fun AgendaRestRun(
    row: CalendarAgendaRow.RestRun,
    datePattern: DateTimeFormatter,
    shortDatePattern: DateTimeFormatter,
) {
    Row(
        Modifier
            .fillMaxWidth()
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
) {
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.calendar_session_heading, session.programName, session.sessionName),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                stringResource(R.string.calendar_phase_day, session.phaseName, session.dayNumber, session.dayCount),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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

private fun CalendarAgendaRow.includes(date: LocalDate?): Boolean =
    date != null &&
        when (this) {
            is CalendarAgendaRow.Day -> this.date == date
            is CalendarAgendaRow.RestRun -> date in from..through
            is CalendarAgendaRow.WeekHeader -> false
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
