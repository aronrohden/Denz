package dk.rohden.denz.home.ui

import dk.rohden.denz.data.program.ProgramRepository
import dk.rohden.denz.data.schedule.ScheduleRecoveryAdapter
import dk.rohden.denz.data.schedule.ScheduleSnapshot
import dk.rohden.denz.data.schedule.ScheduleSource
import dk.rohden.denz.data.schedule.WorkoutLoggingBridge
import dk.rohden.denz.domain.program.Session
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.Performed
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.domain.schedule.ProjectionEntry
import dk.rohden.denz.domain.schedule.StartAheadChoice
import dk.rohden.denz.recovery.ui.ExecutionRecoveryPillMapper
import dk.rohden.denz.recovery.ui.RecoveryPillModel
import dk.rohden.denz.schedule.ui.ScheduleActionHandler
import dk.rohden.denz.schedule.ui.ScheduleActions
import dk.rohden.denz.schedule.ui.StartActionResult
import dk.rohden.denz.schedule.ui.StartActions
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject

private const val MILLIS_PER_MINUTE = 60_000L

/** The planned sessions as Home reads and starts them. */
internal interface HomeSchedule {
    /** The instance that starts use too, so that one offer takes back whatever was applied last. */
    val actions: ScheduleActionHandler

    /** The schedule of the active programs, calculated again when the day changes. */
    fun observeSchedule(): Flow<ScheduleSnapshot>

    /** The workouts started on [day]. */
    fun observePerformed(day: LocalDate): Flow<List<Performed>>

    fun observeSession(sessionId: String): Flow<Session?>

    /** Emits at once and then at the start of every minute. */
    fun observeMinutes(): Flow<Unit>

    /** The warning for starting [session] now, as its preview shows it; null when there is none. */
    suspend fun startWarning(
        snapshot: ScheduleSnapshot,
        session: ProjectionEntry.Session,
    ): RecoveryPillModel?

    suspend fun start(
        projection: Projection,
        occurrence: OccurrenceKey,
        today: LocalDate,
        choice: StartAheadChoice?,
    ): StartActionResult

    /** The id of the workout whose log shows [logId]. */
    fun logDestination(logId: String): String?
}

internal class StoreHomeSchedule
    @Inject
    constructor(
        private val schedules: ScheduleSource,
        private val programs: ProgramRepository,
        private val workoutLogging: WorkoutLoggingBridge,
        private val startActions: StartActions,
        override val actions: ScheduleActions,
        private val recovery: ScheduleRecoveryAdapter,
        private val clock: Clock,
    ) : HomeSchedule {
        override fun observeSchedule(): Flow<ScheduleSnapshot> = schedules.observeProjections()

        override fun observePerformed(day: LocalDate): Flow<List<Performed>> =
            workoutLogging.observePerformedInRange(day.toEpochDay(), day.toEpochDay())

        override fun observeSession(sessionId: String): Flow<Session?> = programs.observeSession(sessionId)

        override fun observeMinutes(): Flow<Unit> =
            flow {
                while (true) {
                    emit(Unit)
                    delay(MILLIS_PER_MINUTE - clock.millis().mod(MILLIS_PER_MINUTE))
                }
            }

        override suspend fun startWarning(
            snapshot: ScheduleSnapshot,
            session: ProjectionEntry.Session,
        ): RecoveryPillModel? {
            val state = recovery.warningsForStarting(snapshot, session, clock.instant())
            return ExecutionRecoveryPillMapper.map(
                session,
                state.warningsByOccurrence[session.occurrence].orEmpty(),
                state.inputs,
            )
        }

        override suspend fun start(
            projection: Projection,
            occurrence: OccurrenceKey,
            today: LocalDate,
            choice: StartAheadChoice?,
        ): StartActionResult = startActions.start(projection, occurrence, today, choice)

        override fun logDestination(logId: String): String? = workoutLogging.logDestination(logId)?.logId
    }
