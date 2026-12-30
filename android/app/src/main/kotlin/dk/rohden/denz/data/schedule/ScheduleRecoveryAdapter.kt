package dk.rohden.denz.data.schedule

import dk.rohden.denz.data.program.PlanSource
import dk.rohden.denz.data.program.ProgramRepository
import dk.rohden.denz.data.recovery.RecoveryInputsReader
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.session
import dk.rohden.denz.domain.recovery.Moment
import dk.rohden.denz.domain.recovery.PerformedRecoverySession
import dk.rohden.denz.domain.recovery.PlannedRecoverySession
import dk.rohden.denz.domain.recovery.RecoveryCandidate
import dk.rohden.denz.domain.recovery.RecoveryExecutionCheck
import dk.rohden.denz.domain.recovery.RecoveryInputs
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.domain.recovery.RecoveryWarning
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.domain.schedule.ProjectionEntry
import dk.rohden.denz.domain.schedule.SessionStatus
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject

/** Recovery warnings keyed by the projected occurrence they describe. */
data class ScheduleRecoveryState(
    val inputs: RecoveryInputs = RecoveryInputs.empty(),
    val warningsByOccurrence: Map<OccurrenceKey, List<RecoveryWarning>> = emptyMap(),
)

internal typealias ScheduleRecoveryCheck =
    (
        RecoveryCandidate,
        List<PerformedRecoverySession>,
        List<PlannedRecoverySession>,
        RecoveryInputs,
        Boolean,
    ) -> List<RecoveryWarning>

/** Adapts shared schedule projections and plan rows to recovery's execution-time check. */
class ScheduleRecoveryAdapter internal constructor(
    private val programs: PlanSource,
    private val recoveryInputs: RecoveryInputsReader,
    private val workoutLogging: WorkoutLoggingBridge,
    @DefaultDispatcher private val dispatcher: CoroutineDispatcher,
    private val check: ScheduleRecoveryCheck,
) {
    @Inject
    constructor(
        programs: ProgramRepository,
        recoveryInputs: RecoveryInputsReader,
        workoutLogging: WorkoutLoggingBridge,
        @DefaultDispatcher dispatcher: CoroutineDispatcher,
    ) : this(programs, recoveryInputs, workoutLogging, dispatcher, RecoveryExecutionCheck::check)

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeWarnings(snapshots: Flow<ScheduleSnapshot>): Flow<ScheduleRecoveryState> =
        snapshots
            .flatMapLatest { snapshot ->
                combine(
                    recoveryInputs.observe(),
                    observePlans(snapshot.projections),
                    workoutLogging.observePerformedInRange(
                        snapshot.today.date
                            .minusDays(RECOVERY_HISTORY_DAYS)
                            .toEpochDay(),
                        snapshot.today.date.toEpochDay(),
                    ),
                ) { inputs, trees, performed ->
                    evaluate(snapshot, inputs, trees, performed)
                }
            }.distinctUntilChanged()
            .flowOn(dispatcher)

    suspend fun warningsFor(snapshot: ScheduleSnapshot): ScheduleRecoveryState =
        withContext(dispatcher) {
            observeWarnings(flowOf(snapshot)).first()
        }

    /** Checks the selected session at the instant it would start, rather than on its scheduled date. */
    suspend fun warningsForStarting(
        snapshot: ScheduleSnapshot,
        candidate: ProjectionEntry.Session,
        startedAt: Instant,
    ): ScheduleRecoveryState =
        withContext(dispatcher) {
            val inputs = recoveryInputs.observe().first()
            if (inputs.mode == RecoveryMode.OFF) return@withContext ScheduleRecoveryState(inputs)
            val projection =
                snapshot.projections.firstOrNull {
                    it.programId == candidate.programId && it.run.id == candidate.occurrence.runId
                } ?: return@withContext ScheduleRecoveryState(inputs)
            val scheduled =
                projection.sessions.firstOrNull { it.occurrence == candidate.occurrence }
                    ?: return@withContext ScheduleRecoveryState(inputs)
            val plans = observePlans(snapshot.projections).first().filterNotNull().associateBy(Program::id)
            val candidatePlan =
                plans[candidate.programId]?.session(candidate.sessionId)
                    ?: return@withContext ScheduleRecoveryState(inputs)
            val exerciseIds = candidatePlan.blocks.filter { it.exercise != null }.map { it.exerciseId }
            val zone = snapshot.today.zone
            val startDate = startedAt.atZone(zone).toLocalDate()
            val windowStart = startDate.minusDays(RECOVERY_HISTORY_DAYS)
            val windowEnd = startDate.plusDays(RECOVERY_PROJECTION_DAYS)
            val planned =
                snapshot.projections
                    .flatMap { it.recoveryCandidates(plans, windowStart, windowEnd, zone, inputs) }
                    .filterNot { it.session.occurrence == scheduled.occurrence }
                    .map { it.planned.session }
            val performed =
                workoutLogging
                    .observePerformedInRange(windowStart.toEpochDay(), startDate.toEpochDay())
                    .first()
                    .toRecoverySessions(zone)
            val immediate =
                RecoveryCandidate(
                    sessionId = scheduled.sessionId,
                    programId = scheduled.programId,
                    moment = Moment.at(startedAt, zone),
                    exerciseIds = exerciseIds,
                )
            val warnings = check(immediate, performed, planned, inputs, true)
            ScheduleRecoveryState(inputs, mapOf(scheduled.occurrence to warnings))
        }

    private fun observePlans(projections: List<Projection>): Flow<List<Program?>> {
        val programIds = projections.map(Projection::programId).distinct()
        if (programIds.isEmpty()) return flowOf(emptyList())
        return combine(programIds.map(programs::observeTree)) { trees -> trees.toList() }
    }

    private fun evaluate(
        snapshot: ScheduleSnapshot,
        inputs: RecoveryInputs,
        trees: List<Program?>,
        performedRecords: List<dk.rohden.denz.domain.schedule.Performed>,
    ): ScheduleRecoveryState =
        if (inputs.mode == RecoveryMode.OFF) {
            ScheduleRecoveryState(inputs)
        } else {
            evaluateEnabled(snapshot, inputs, trees, performedRecords)
        }

    private fun evaluateEnabled(
        snapshot: ScheduleSnapshot,
        inputs: RecoveryInputs,
        trees: List<Program?>,
        performedRecords: List<dk.rohden.denz.domain.schedule.Performed>,
    ): ScheduleRecoveryState {
        val plans = trees.filterNotNull().associateBy(Program::id)
        val windowStart = snapshot.today.date.minusDays(RECOVERY_HISTORY_DAYS)
        val windowEnd = snapshot.today.date.plusDays(RECOVERY_PROJECTION_DAYS)
        val candidates =
            snapshot.projections
                .flatMap { projection ->
                    projection.recoveryCandidates(plans, windowStart, windowEnd, snapshot.today.zone, inputs)
                }
        return if (candidates.isEmpty()) {
            ScheduleRecoveryState(inputs)
        } else {
            val planned = candidates.map(RecoveryCandidateEntry::planned)
            val performed = performedRecords.toRecoverySessions(snapshot.today.zone)
            val warnings =
                candidates
                    .mapNotNull { entry ->
                        val otherPlanned =
                            planned
                                .filterNot {
                                    it.occurrence == entry.session.occurrence
                                }.map { it.session }
                        val found = check(entry.candidate, performed, otherPlanned, inputs, true)
                        if (found.isEmpty()) null else entry.session.occurrence to found
                    }.toMap()
            ScheduleRecoveryState(inputs, warnings)
        }
    }
}

private data class RecoveryCandidateEntry(
    val session: ProjectionEntry.Session,
    val candidate: RecoveryCandidate,
    val planned: PlannedEntry,
)

private data class PlannedEntry(
    val occurrence: OccurrenceKey,
    val session: PlannedRecoverySession,
)

private fun Projection.recoveryCandidates(
    programs: Map<String, Program>,
    windowStart: LocalDate,
    windowEnd: LocalDate,
    zone: ZoneId,
    inputs: RecoveryInputs,
): List<RecoveryCandidateEntry> =
    sessions.mapNotNull { session ->
        if (session.status != SessionStatus.TODAY && session.status != SessionStatus.PLANNED) return@mapNotNull null
        if (session.date.isBefore(windowStart) || session.date.isAfter(windowEnd)) return@mapNotNull null
        val planSession = programs[programId]?.session(session.sessionId) ?: return@mapNotNull null
        val exerciseIds = planSession.blocks.filter { it.exercise != null }.map { it.exerciseId }
        val moment = session.recoveryMoment(zone)
        val muscles =
            exerciseIds.fold(dk.rohden.denz.domain.recovery.MuscleSet.EMPTY) { accumulated, exerciseId ->
                accumulated.union(inputs.musclesForExercise(exerciseId))
            }
        val planned =
            PlannedEntry(
                occurrence = session.occurrence,
                session =
                    PlannedRecoverySession(
                        programId = programId,
                        programName = programName,
                        sessionId = session.sessionId,
                        sessionName = session.name,
                        moment = moment,
                        muscles = muscles,
                    ),
            )
        RecoveryCandidateEntry(
            session = session,
            candidate = RecoveryCandidate(session.sessionId, programId, moment, exerciseIds),
            planned = planned,
        )
    }

private fun ProjectionEntry.Session.recoveryMoment(zone: ZoneId): Moment =
    timeOfDayMinutes
        ?.takeIf { it in VALID_SESSION_MINUTES }
        ?.let { Moment.at(date, LocalTime.of(it / MINUTES_PER_HOUR, it % MINUTES_PER_HOUR), zone) }
        ?: Moment.dateOnly(date)

private fun List<dk.rohden.denz.domain.schedule.Performed>.toRecoverySessions(
    phoneZone: ZoneId,
): List<PerformedRecoverySession> =
    map { record ->
        PerformedRecoverySession(
            logId = record.logId,
            sessionName = record.displayName,
            programId = record.programId,
            programName = record.programName,
            moment = Moment.at(record.startedAt, phoneZone),
            exerciseIds = record.exerciseIds.toList(),
        )
    }

private const val MINUTES_PER_HOUR = 60
private const val RECOVERY_HISTORY_DAYS = 7L
private const val RECOVERY_PROJECTION_DAYS = 14L
private val VALID_SESSION_MINUTES = 0 until 24 * MINUTES_PER_HOUR
