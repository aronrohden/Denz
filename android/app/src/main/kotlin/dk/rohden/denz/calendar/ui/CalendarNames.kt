package dk.rohden.denz.calendar.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R

/** A program row without a program of its own is "Other". */
@Composable
internal fun calendarProgramName(name: String?): String = name ?: stringResource(R.string.calendar_other_program)

@Composable
internal fun CalendarSessionRow.displayName(): String =
    sessionName
        ?: sessionNumber?.let { stringResource(R.string.program_session, it) }
        ?: stringResource(R.string.calendar_workout)

/** Null for a row outside the schedule, which has no position. */
@Composable
internal fun CalendarSessionRow.phaseLabel(): String? =
    phaseName ?: phaseNumber?.let { stringResource(R.string.program_phase, it) }

/** A day's sessions: the timed ones by time, then by program and plan order. */
internal val calendarDayOrder =
    compareBy<CalendarSessionRow> { it.timeOfDayMinutes == null }
        .thenBy { it.timeOfDayMinutes ?: Int.MAX_VALUE }
        .thenBy { it.programStartDay }
        .thenBy { it.programName == null }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.programName.orEmpty() }
        .thenBy { it.planOrder }
