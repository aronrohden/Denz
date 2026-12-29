package dk.rohden.denz.calendar.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzBottomSheet
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.recovery.ui.RecoveryWarningPill
import dk.rohden.denz.schedule.ui.ScheduleStatus
import dk.rohden.denz.schedule.ui.ScheduleStatusIcon
import dk.rohden.denz.schedule.ui.asScheduleStatus
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private const val MINUTES_PER_HOUR = 60

@Composable
internal fun DaySheet(
    day: CalendarMonthDay,
    onDismiss: () -> Unit,
    onSessionSelect: (CalendarSessionRow) -> Unit,
    onRestSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val regional = LocalRegionalSettings.current
    val datePattern = remember(regional.locale) { DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", regional.locale) }
    val timePattern =
        remember(regional.locale, regional.timePattern) {
            DateTimeFormatter.ofPattern(regional.timePattern, regional.locale)
        }
    val sessions = day.sessions.sortedWith(daySheetSessionOrder)
    val restPrograms = day.programs.filter { it.sessions.isEmpty() }
    DenzBottomSheet(onDismiss = onDismiss, modifier = modifier.testTag("calendar_day_sheet")) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 8.dp),
        ) {
            Text(
                stringResource(R.string.calendar_day_sheet_title, day.date.format(datePattern)),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            if (sessions.isEmpty() && restPrograms.isEmpty()) {
                Text(
                    stringResource(R.string.calendar_day_no_sessions),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            }
            sessions.forEach { session ->
                DaySheetSession(
                    session = session,
                    onClick = { onSessionSelect(session) },
                    timePattern = timePattern,
                )
            }
            restPrograms.forEach { program ->
                DaySheetRest(program.programName, onRestSelect)
            }
        }
    }
}

@Composable
private fun DaySheetRest(
    programName: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ScheduleStatusIcon(ScheduleStatus.REST, Modifier.size(24.dp), contentDescription = null)
        Text(
            stringResource(
                R.string.calendar_session_heading,
                programName,
                stringResource(R.string.calendar_status_rest),
            ),
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

@Composable
private fun DaySheetSession(
    session: CalendarSessionRow,
    onClick: () -> Unit,
    timePattern: DateTimeFormatter,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .testTag("calendar_session_row_${session.occurrenceKey}")
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ScheduleStatusIcon(session.status.asScheduleStatus(), Modifier.size(24.dp), contentDescription = null)
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.calendar_session_heading, session.programName, session.sessionName),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                stringResource(session.status.asScheduleStatus().label),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            session.recoveryWarning?.let { warning ->
                RecoveryWarningPill(warning, Modifier.padding(top = 4.dp))
            }
        }
        session.timeOfDayMinutes?.let { minutes ->
            val time = LocalTime.of(minutes / MINUTES_PER_HOUR, minutes % MINUTES_PER_HOUR)
            Text(time.format(timePattern), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private val daySheetSessionOrder =
    compareBy<CalendarSessionRow> { it.timeOfDayMinutes == null }
        .thenBy { it.timeOfDayMinutes ?: Int.MAX_VALUE }
        .thenBy { it.programStartDay }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.programName }
        .thenBy { it.planOrder }
