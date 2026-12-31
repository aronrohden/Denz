package dk.rohden.denz.workout.ui

import dk.rohden.denz.data.program.ProgramRepository
import dk.rohden.denz.data.recovery.ProjectedSession
import dk.rohden.denz.data.recovery.ProjectedSessionsSource
import dk.rohden.denz.data.recovery.RecoveryInputsReader
import dk.rohden.denz.data.schedule.WorkoutLoggingBridge
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.session
import dk.rohden.denz.domain.recovery.Moment
import dk.rohden.denz.domain.recovery.MuscleSet
import dk.rohden.denz.domain.recovery.PerformedRecoverySession
import dk.rohden.denz.domain.recovery.PlannedRecoverySession
import dk.rohden.denz.domain.recovery.RecoveryCandidate
import dk.rohden.denz.domain.recovery.RecoveryExecutionCheck
import dk.rohden.denz.domain.recovery.RecoveryInputs
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.domain.recovery.RecoveryWarning
import dk.rohden.denz.domain.recovery.VALID_SESSION_MINUTES
import dk.rohden.denz.domain.schedule.Performed
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.recovery.ui.ExecutionRecoveryPillMapper
import dk.rohden.denz.recovery.ui.RecoveryPillModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import javax.inject.Inject

private const val PERFORMED_DAYS = 7L
private const val PLANNED_DAYS = 7
private const val MINUTES_PER_HOUR = 60

internal typealias WorkoutRecoveryCheck =
    (
        RecoveryCandidate,
        List<PerformedRecoverySession>,
        List<PlannedRecoverySession>,
        RecoveryInputs,
        Boolean,
    ) -> List<RecoveryWarning>

/** What is checked: the exercises that no plan check has seen, by entry id. */
private data class RecoveryRequest(
    val workoutId: String,
    val startedAt: Instant,
    val zone: ZoneId,
    val programId: String?,
    val sessionId: String?,
    val exercises: Map<String, String>,
)

/**
 * The recovery warnings of a running workout: every exercise of a quick one, and the added or replaced ones of a
 * planned one. They only inform, and nothing waits for them.
 */
class WorkoutRecoveryReader internal constructor(
    private val recoveryInputs: RecoveryInputsReader,
    private val workoutLogging: WorkoutLoggingBridge,
    private val projectedSessions: ProjectedSessionsSource,
    private val programs: ProgramRepository,
    private val check: WorkoutRecoveryCheck,
) {
    @Inject
    constructor(
        recoveryInputs: RecoveryInputsReader,
        workoutLogging: WorkoutLoggingBridge,
        projectedSessions: ProjectedSessionsSource,
        programs: ProgramRepository,
    ) : this(recoveryInputs, workoutLogging, projectedSessions, programs, RecoveryExecutionCheck::check)

    /** By exercise entry id; only the entries with a warning. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observe(workouts: Flow<Workout?>): Flow<Map<String, RecoveryPillModel>> =
        workouts
            .map { it?.request() }
            .distinctUntilChanged()
            .flatMapLatest { request ->
                if (request == null || request.exercises.isEmpty()) flowOf(emptyMap()) else warnings(request)
            }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun warnings(request: RecoveryRequest): Flow<Map<String, RecoveryPillModel>> =
        recoveryInputs.observe().flatMapLatest { inputs ->
            if (inputs.mode == RecoveryMode.OFF) {
                flowOf(emptyMap())
            } else {
                val day = request.startedAt.atZone(request.zone).toLocalDate()
                combine(performed(request, day), planned(request, day, inputs)) { performed, planned ->
                    request.check(performed, planned, inputs)
                }
            }
        }

    private fun RecoveryRequest.check(
        performed: List<PerformedRecoverySession>,
        planned: List<PlannedRecoverySession>,
        inputs: RecoveryInputs,
    ): Map<String, RecoveryPillModel> =
        exercises
            .mapNotNull { (entryId, exerciseId) ->
                val candidate =
                    RecoveryCandidate(sessionId, programId, Moment.at(startedAt, zone), listOf(exerciseId))
                val found = check(candidate, performed, planned, inputs, true)
                ExecutionRecoveryPillMapper.map(found, inputs)?.let { entryId to it }
            }.toMap()

    private fun performed(
        request: RecoveryRequest,
        day: LocalDate,
    ): Flow<List<PerformedRecoverySession>> =
        workoutLogging
            .observePerformedInRange(day.minusDays(PERFORMED_DAYS).toEpochDay(), day.toEpochDay())
            .map { records -> records.filter { it.logId != request.workoutId }.map { it.toRecovery(request.zone) } }

    private fun Performed.toRecovery(zone: ZoneId) =
        PerformedRecoverySession(
            logId = logId,
            sessionName = displayName,
            programId = programId.ifEmpty { null },
            programName = programName.ifEmpty { null },
            moment = Moment.at(startedAt, zone),
            exerciseIds = exerciseIds.toList(),
        )

    /** The sessions planned from the workout's day on, without the one being performed. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun planned(
        request: RecoveryRequest,
        day: LocalDate,
        inputs: RecoveryInputs,
    ): Flow<List<PlannedRecoverySession>> =
        projectedSessions
            .observeUpcoming(day, PLANNED_DAYS + 1)
            .map { sessions -> sessions.filterNot { it.sessionId == request.sessionId && it.date == day } }
            .flatMapLatest { sessions ->
                val programIds = sessions.map { it.programId }.distinct()
                if (programIds.isEmpty()) {
                    flowOf(emptyList())
                } else {
                    combine(programIds.map(programs::observeTree)) { trees ->
                        val byId = trees.filterNotNull().associateBy(Program::id)
                        sessions.mapNotNull { it.toRecovery(byId[it.programId], request.zone, inputs) }
                    }
                }
            }

    private fun ProjectedSession.toRecovery(
        program: Program?,
        zone: ZoneId,
        inputs: RecoveryInputs,
    ): PlannedRecoverySession? {
        val session = program?.session(sessionId) ?: return null
        val time =
            timeOfDayMinutes
                ?.takeIf { it in VALID_SESSION_MINUTES }
                ?.let { LocalTime.of(it / MINUTES_PER_HOUR, it % MINUTES_PER_HOUR) }
        return PlannedRecoverySession(
            programId = programId,
            programName = programName,
            sessionId = sessionId,
            sessionName = session.name,
            moment = time?.let { Moment.at(date, it, zone) } ?: Moment.dateOnly(date),
            muscles =
                session.blocks
                    .filter { it.exercise != null }
                    .fold(MuscleSet.EMPTY) { muscles, block ->
                        muscles.union(inputs.musclesForExercise(block.exerciseId))
                    },
        )
    }
}

private fun Workout.request() =
    RecoveryRequest(
        workoutId = id,
        startedAt = startedAt,
        zone = zoneOrUtc(zoneId),
        programId = programId,
        sessionId = occurrence?.sessionId,
        exercises =
            exercises
                .filter { isQuick || it.blockId == null }
                .associate { it.id to it.exerciseId },
    )

private fun zoneOrUtc(id: String): ZoneId =
    try {
        ZoneId.of(id)
    } catch (_: DateTimeException) {
        ZoneOffset.UTC
    }
