package dk.rohden.denz.testing

import dk.rohden.denz.data.schedule.ScheduleDay
import dk.rohden.denz.data.schedule.ScheduleSnapshot
import dk.rohden.denz.domain.program.Session
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.Performed
import dk.rohden.denz.domain.schedule.PerformedState
import dk.rohden.denz.domain.schedule.ProgramRun
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.domain.schedule.ProjectionEntry
import dk.rohden.denz.domain.schedule.SessionPosition
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.domain.schedule.SlotKey
import dk.rohden.denz.domain.schedule.StartAheadChoice
import dk.rohden.denz.home.ui.CurrentState
import dk.rohden.denz.home.ui.HomeSchedule
import dk.rohden.denz.home.ui.HomeUiState
import dk.rohden.denz.recovery.ui.RecoveryPillModel
import dk.rohden.denz.schedule.ui.StartActionResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** A Saturday, so that Tomorrow is a Sunday. */
internal val HOME_TODAY: LocalDate = LocalDate.of(2027, 1, 2)

/** What Home reads of the schedule, and the starts it asks for. */
internal class FakeHomeSchedule(
    snapshot: ScheduleSnapshot? = homeSchedule(),
) : HomeSchedule {
    override val actions = FakeScheduleActions()
    val snapshot = MutableStateFlow(snapshot)
    val performed = MutableStateFlow(emptyList<Performed>())

    /** A session is read once it has an entry here; null stands for one that is gone. */
    val sessions = MutableStateFlow(emptyMap<String, Session?>())
    val minutes = MutableStateFlow(0)
    var warning: suspend (ProjectionEntry.Session) -> RecoveryPillModel? = { null }
    var startResult: (StartAheadChoice?) -> StartActionResult = { StartActionResult.Started(STARTED_WORKOUT_ID) }
    val starts = mutableListOf<Pair<OccurrenceKey, StartAheadChoice?>>()

    override fun observeSchedule(): Flow<ScheduleSnapshot> = snapshot.filterNotNull()

    override fun observePerformed(day: LocalDate): Flow<List<Performed>> =
        performed.map { records ->
            records.filter {
                it.startedAt.atZone(ZoneOffset.UTC).toLocalDate() == day
            }
        }

    override fun observeSession(sessionId: String): Flow<Session?> =
        sessions.filter { sessionId in it }.map { it[sessionId] }

    override fun observeMinutes(): Flow<Unit> = minutes.map {}

    override suspend fun startWarning(
        snapshot: ScheduleSnapshot,
        session: ProjectionEntry.Session,
    ): RecoveryPillModel? = warning(session)

    override suspend fun start(
        projection: Projection,
        occurrence: OccurrenceKey,
        today: LocalDate,
        choice: StartAheadChoice?,
    ): StartActionResult {
        starts += occurrence to choice
        return startResult(choice)
    }

    override fun logDestination(logId: String): String = logId
}

/** A session of [program] on [date], with the status that a projection gives such a date. */
internal fun projectedSession(
    name: String?,
    date: LocalDate = HOME_TODAY,
    program: String = "Strength",
    timeOfDayMinutes: Int? = null,
    status: SessionStatus = if (date == HOME_TODAY) SessionStatus.TODAY else SessionStatus.PLANNED,
    position: SessionPosition = SessionPosition(program, "base", "Base", 1, 1, 0, 1, 3),
    planOrder: Int = 0,
) = ProjectionEntry.Session(
    programId = program,
    programName = program,
    date = date,
    occurrence = OccurrenceKey("run-$program", SlotKey(position.phaseId, 0, "day-$name"), name.orEmpty()),
    sessionId = name.orEmpty(),
    name = name,
    timeOfDayMinutes = timeOfDayMinutes,
    status = status,
    position = position,
    planOrder = planOrder,
)

/** One active program for each program of [sessions], started in the order that they are first named. */
internal fun homeSchedule(
    vararg sessions: ProjectionEntry.Session,
    today: LocalDate = HOME_TODAY,
): ScheduleSnapshot {
    val projections =
        sessions.groupBy { it.programId }.entries.mapIndexed { index, (program, entries) ->
            Projection(
                programId = program,
                programName = program,
                run = ProgramRun("run-$program", program, Instant.EPOCH, today.minusDays(30L - index)),
                entries = entries.sortedBy { it.date },
                currentPhaseId = null,
                endDate = null,
                isComplete = false,
            )
        }
    return ScheduleSnapshot(ScheduleDay(today, ZoneOffset.UTC), projections)
}

/** A workout of [session], started on the day that it is planned. */
internal fun performedWorkout(
    session: ProjectionEntry.Session,
    state: PerformedState,
    logId: String = "log-${session.sessionId}",
) = Performed(
    occurrence = session.occurrence,
    programId = session.programId,
    logId = logId,
    startedAt =
        session.date
            .atTime(12, 0)
            .toInstant(ZoneOffset.UTC),
    zoneId = "UTC",
    state = state,
    displayName = session.name.orEmpty(),
    programName = session.programName,
)

/** What the Current view shows, once it has loaded. */
internal val HomeUiState.loaded: CurrentState.Loaded get() = current as CurrentState.Loaded
