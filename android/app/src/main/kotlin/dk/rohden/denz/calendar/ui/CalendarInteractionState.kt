package dk.rohden.denz.calendar.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dk.rohden.denz.data.schedule.WorkoutLogDestination
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.ScheduleIntent
import dk.rohden.denz.domain.schedule.ScheduleScope
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.schedule.ui.ScheduleStatus
import java.time.LocalDate

@Stable
internal class CalendarInteractionState(
    private val getScheduleScopes: (String, OccurrenceKey, Boolean) -> List<ScheduleScope>,
    private val applyIntent: (String, ScheduleIntent) -> Unit,
    private val logDestination: (String) -> WorkoutLogDestination?,
) {
    var detail by mutableStateOf<CalendarDetail?>(null)
    var missedSession by mutableStateOf<CalendarSessionRow?>(null)
    var scopeRequest by mutableStateOf<CalendarScopeRequest?>(null)

    fun showRest(
        from: LocalDate,
        through: LocalDate,
    ) {
        detail = CalendarDetail(ScheduleStatus.REST, from, through)
    }

    fun pickUpTheSlack(programId: String) {
        applyIntent(programId, ScheduleIntent.PickUpTheSlack)
        missedSession = null
    }

    fun scheduleScopes(
        programId: String,
        occurrence: OccurrenceKey,
        push: Boolean,
    ): List<ScheduleScope> = getScheduleScopes(programId, occurrence, push)

    fun requestScope(
        programId: String,
        occurrence: OccurrenceKey,
        push: Boolean,
    ) {
        val scopes = scheduleScopes(programId, occurrence, push)
        if (scopes.isEmpty()) return
        val request = CalendarScopeRequest(programId, occurrence, push, scopes)
        if (scopes.size == 1) {
            applyScope(request, scopes.single())
        } else {
            missedSession = null
            scopeRequest = request
        }
    }

    fun applyScope(
        request: CalendarScopeRequest,
        scope: ScheduleScope,
    ) {
        val intent =
            if (request.push) {
                ScheduleIntent.Push(request.occurrence, scope)
            } else {
                ScheduleIntent.Skip(request.occurrence, scope)
            }
        applyIntent(request.programId, intent)
        scopeRequest = null
        missedSession = null
    }

    fun selectSession(
        session: CalendarSessionRow,
        onSessionSelect: (CalendarSessionRow) -> Unit,
        onOpenWorkoutLog: ((WorkoutLogDestination) -> Unit)?,
    ) {
        when (session.status) {
            SessionStatus.DONE -> {
                val destination = session.logId?.let(logDestination)
                if (destination != null && onOpenWorkoutLog != null) {
                    onOpenWorkoutLog(destination)
                } else {
                    detail = CalendarDetail(ScheduleStatus.DONE, session.date, session.date)
                }
            }

            SessionStatus.SKIPPED -> {
                detail = CalendarDetail(ScheduleStatus.SKIPPED, session.date, session.date)
            }

            SessionStatus.MISSED -> {
                missedSession = session
            }

            SessionStatus.TODAY, SessionStatus.PLANNED -> {
                onSessionSelect(session)
            }
        }
    }
}

internal data class CalendarScopeRequest(
    val programId: String,
    val occurrence: OccurrenceKey,
    val push: Boolean,
    val scopes: List<ScheduleScope>,
)

internal data class CalendarDetail(
    val status: ScheduleStatus,
    val from: LocalDate,
    val through: LocalDate,
)
