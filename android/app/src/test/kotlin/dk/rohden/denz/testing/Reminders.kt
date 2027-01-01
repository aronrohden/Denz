package dk.rohden.denz.testing

import dk.rohden.denz.data.schedule.ScheduleDay
import dk.rohden.denz.data.schedule.ScheduleSnapshot
import dk.rohden.denz.data.schedule.ScheduleSource
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.ProgramRun
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.domain.schedule.ProjectionEntry
import dk.rohden.denz.domain.schedule.SessionPosition
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.domain.schedule.SlotKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

internal const val RUN_ID = "0f8fad5b-d9cb-469f-a165-000000000001"
internal const val PROGRAM_ID = "0f8fad5b-d9cb-469f-a165-000000000002"
internal const val PHASE_ID = "0f8fad5b-d9cb-469f-a165-000000000003"
internal const val DAY_ID = "0f8fad5b-d9cb-469f-a165-000000000004"
internal const val PUSH_ID = "0f8fad5b-d9cb-469f-a165-0000000000a1"
internal const val RUN_SESSION_ID = "0f8fad5b-d9cb-469f-a165-0000000000a2"
internal const val MOBILITY_ID = "0f8fad5b-d9cb-469f-a165-0000000000a3"

internal fun occurrence(sessionId: String) = OccurrenceKey(RUN_ID, SlotKey(PHASE_ID, 0, DAY_ID), sessionId)

/** The projected schedule of one program, changed by a test as the user or a sync would. */
internal class FakeSchedule(
    today: LocalDate,
    zone: ZoneId,
) : ScheduleSource {
    private val snapshot = MutableStateFlow(ScheduleSnapshot(ScheduleDay(today, zone), emptyList()))

    val today: LocalDate get() = snapshot.value.today.date

    override fun observeProjections(horizonDays: Long): Flow<ScheduleSnapshot> = snapshot

    fun plan(
        sessionId: String,
        name: String,
        time: String? = null,
        status: SessionStatus = SessionStatus.TODAY,
        date: LocalDate = today,
    ) = sessions { others ->
        others.filterNot { it.sessionId == sessionId } +
            ProjectionEntry.Session(
                programId = PROGRAM_ID,
                programName = "Strength",
                date = date,
                occurrence = occurrence(sessionId),
                sessionId = sessionId,
                name = name,
                timeOfDayMinutes = time?.let { LocalTime.parse(it).toSecondOfDay() / 60 },
                status = status,
                position = SessionPosition("Strength", PHASE_ID, "Base", 1, 1, 0, 1, 7),
                planOrder = others.size,
            )
    }

    fun change(
        sessionId: String,
        status: SessionStatus,
        date: LocalDate = today,
    ) = sessions { all ->
        all.map { if (it.sessionId == sessionId) it.copy(status = status, date = date) else it }
    }

    fun travelTo(zone: ZoneId) = snapshot.update { it.copy(today = ScheduleDay(today, zone)) }

    fun dayPasses(days: Long = 1) =
        snapshot.update { it.copy(today = ScheduleDay(today.plusDays(days), it.today.zone)) }

    private fun sessions(change: (List<ProjectionEntry.Session>) -> List<ProjectionEntry.Session>) =
        snapshot.update { current ->
            val sessions = change(current.projections.flatMap { it.sessions })
            val run = ProgramRun(RUN_ID, PROGRAM_ID, Instant.EPOCH, today)
            current.copy(
                projections = listOf(Projection(PROGRAM_ID, "Strength", run, sessions, PHASE_ID, null, false)),
            )
        }
}
