package dk.rohden.denz.calendar.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R
import dk.rohden.denz.recovery.ui.RecoveryPillModel
import dk.rohden.denz.schedule.ui.asScheduleStatus
import java.time.format.DateTimeFormatter

@Composable
internal fun monthDayDescription(
    day: CalendarMonthDay,
    datePattern: DateTimeFormatter,
): String {
    val descriptions =
        buildList {
            add(day.date.format(datePattern))
            if (day.isToday) add(stringResource(R.string.calendar_day_today_marker))
            day.programs.forEach { addAll(it.accessibilityDescriptions()) }
            if (day.programs.isEmpty()) add(stringResource(R.string.calendar_day_no_sessions))
        }
    return descriptions.joinToString(", ")
}

@Composable
private fun CalendarProgramDay.accessibilityDescriptions(): List<String> =
    if (sessions.isEmpty()) {
        listOf(
            listOf(
                calendarProgramName(programName),
                stringResource(R.string.calendar_status_rest),
                stringResource(R.string.calendar_status_rest_spoken),
            ).joinToString(", "),
        )
    } else {
        val program = calendarProgramName(programName)
        sessions.flatMap { it.accessibilityDescriptions(program) }
    }

@Composable
private fun CalendarSessionRow.accessibilityDescriptions(programName: String): List<String> =
    buildList {
        add(
            listOf(
                programName,
                displayName(),
                stringResource(status.asScheduleStatus().spokenLabel),
            ).joinToString(", "),
        )
        recoveryWarning?.let { add(it.accessibilityDescription()) }
    }

@Composable
private fun RecoveryPillModel.accessibilityDescription(): String =
    if (furtherGroups == 0) {
        stringResource(R.string.recovery_pill_text, muscleName, elapsedHours, requiredHours)
    } else {
        stringResource(R.string.recovery_pill_text_more, muscleName, elapsedHours, requiredHours, furtherGroups)
    }
