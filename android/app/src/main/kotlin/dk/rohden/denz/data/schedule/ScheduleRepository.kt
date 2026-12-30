package dk.rohden.denz.data.schedule

import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.program.ProgramRepository
import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.schedule.Decision
import dk.rohden.denz.domain.schedule.Performed
import dk.rohden.denz.domain.schedule.ProgramRun
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.domain.schedule.ProjectionEntry
import dk.rohden.denz.domain.schedule.ScheduleProjector
import dk.rohden.denz.domain.schedule.ScheduleSkeleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.yield
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

data class ScheduleSnapshot(
    val today: ScheduleDay,
    val projections: List<Projection>,
    val performed: List<Performed> = emptyList(),
    /** The decisions each run was calculated with, so a write can tell that they have changed since. */
    val decisionIdsByRun: Map<String, Set<String>> = emptyMap(),
) {
    val pendingMissedByProgram: Map<String, List<ProjectionEntry.Session>>
        get() = projections.associate { it.programId to it.pendingMissed }
}

const val DEFAULT_SCHEDULE_HORIZON_DAYS = 400L

/** Just over 100 years, so every month the calendar can page to is calculated. */
const val MAX_SCHEDULE_HORIZON_DAYS = 37_000L

interface ScheduleSource {
    fun observeProjections(horizonDays: Long = DEFAULT_SCHEDULE_HORIZON_DAYS): Flow<ScheduleSnapshot>
}

/** Recalculates active runs from the current program rows on a worker dispatcher. */
@Singleton
class ScheduleRepository internal constructor(
    private val database: DenzDatabase,
    private val programs: ProgramRepository,
    private val ticker: DayTicker,
    private val workoutLogging: WorkoutLoggingBridge,
    @DefaultDispatcher private val dispatcher: CoroutineDispatcher,
    private val calculateProjection: ProjectionCalculator,
    sharingScope: CoroutineScope = CoroutineScope(SupervisorJob() + dispatcher),
    sharing: SharingStarted = SharingStarted.WhileSubscribed(0, 0),
) : ScheduleSource {
    @Inject
    constructor(
        database: DenzDatabase,
        programs: ProgramRepository,
        ticker: DayTicker,
        workoutLogging: WorkoutLoggingBridge,
        @DefaultDispatcher dispatcher: CoroutineDispatcher,
        @ApplicationScope applicationScope: CoroutineScope,
    ) : this(
        database,
        programs,
        ticker,
        workoutLogging,
        dispatcher,
        ::projectSchedule,
        applicationScope,
        SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS, 0),
    )

    private val calculationDispatcher = dispatcher.limitedParallelism(1)
    private val projectionCache = mutableMapOf<String, CachedProjection>()
    private val optimistic = OptimisticDecisions()

    /** How many collectors want each horizon. One projection is calculated, to the furthest of them. */
    private val horizons = MutableStateFlow<Map<Long, Int>>(emptyMap())

    internal fun addOptimisticMutation(
        runId: String,
        additions: List<Decision> = emptyList(),
        tombstoneIds: Set<String> = emptySet(),
    ): Long = optimistic.add(runId, additions, tombstoneIds)

    internal fun finishOptimisticMutation(
        mutationId: Long,
        committed: Boolean,
    ) = optimistic.finish(mutationId, committed)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val shared: SharedFlow<SharedSnapshot> =
        flow {
            val reader = optimistic.openReader()
            try {
                emitAll(projections(reader))
            } finally {
                optimistic.closeReader(reader)
            }
        }.flowOn(calculationDispatcher)
            .shareIn(sharingScope, sharing, replay = 1)

    override fun observeProjections(horizonDays: Long): Flow<ScheduleSnapshot> {
        val wanted = horizonDays.coerceIn(1, MAX_SCHEDULE_HORIZON_DAYS)
        return flow {
            horizons.update { it + (wanted to (it[wanted] ?: 0) + 1) }
            try {
                emitAll(shared.filter { it.horizonDays >= wanted }.map { it.snapshot })
            } finally {
                horizons.update {
                    val others = it.getValue(wanted) - 1
                    if (others == 0) it - wanted else it + (wanted to others)
                }
            }
        }.distinctUntilChanged()
            // Comparing snapshots walks every projected entry, so not on the collector's thread.
            .flowOn(dispatcher)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun projections(reader: OptimisticDecisions.Reader): Flow<SharedSnapshot> =
        combine(
            ticker.today,
            observeActiveInputs(),
            optimistic.pending,
            // Follows the current collectors; a cached projection that reaches further is reused.
            horizons
                .mapNotNull { it.keys.maxOrNull() }
                .distinctUntilChanged(),
        ) { day, active, pending, horizonDays ->
            ProjectionRequest(day, active, pending, horizonDays)
        }.conflate()
            .mapLatest { request -> SharedSnapshot(request.horizonDays, recalculate(request, reader)) }
            .distinctUntilChanged()

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeActiveInputs(): Flow<ActiveScheduleInputs> =
        database
            .programRunDao()
            .observeCurrentActive()
            .distinctUntilChanged()
            .flatMapLatest { runs ->
                val skeletons: Flow<List<Pair<CurrentProgramRunRow, ScheduleSkeleton?>>> =
                    if (runs.isEmpty()) {
                        flowOf(emptyList())
                    } else {
                        val sources = runs.map { programs.observeSkeleton(it.programId) }
                        combine(sources) { values -> runs.zip(values) }.distinctUntilChanged()
                    }
                val appliedSkeletons = skeletons.deferDuringWorkout()
                val decisions: Flow<Map<String, List<ScheduleDecisionEntity>>> =
                    if (runs.isEmpty()) {
                        flowOf(emptyMap())
                    } else {
                        combine(
                            runs.map {
                                database
                                    .scheduleDecisionDao()
                                    .observeForRunIncludingDeleted(
                                        it.runId,
                                    ).distinctUntilChanged()
                            },
                        ) { values ->
                            runs.zip(values).associate { (run, rows) -> run.runId to rows }
                        }
                    }
                combine(
                    appliedSkeletons,
                    decisions,
                    workoutLogging
                        .observePerformed(runs.mapTo(mutableSetOf()) { it.runId })
                        .distinctUntilChanged(),
                ) { runSkeletons, decisionRows, performed ->
                    ActiveScheduleInputs(runSkeletons, decisionRows, performed)
                }
            }.distinctUntilChanged()

    private fun Flow<List<Pair<CurrentProgramRunRow, ScheduleSkeleton?>>>.deferDuringWorkout():
        Flow<List<Pair<CurrentProgramRunRow, ScheduleSkeleton?>>> =
        combine(this, workoutLogging.activeWorkout.distinctUntilChanged()) { latest, active -> latest to active }
            .scan(DeferredSkeletons()) { state: DeferredSkeletons, input ->
                val latest = input.first
                val active = input.second
                when {
                    !state.initialized -> DeferredSkeletons(initialized = true, applied = latest)
                    active -> state
                    else -> DeferredSkeletons(initialized = true, applied = latest)
                }
            }.filter { it.initialized }
            .map { it.applied }
            .distinctUntilChanged()

    private suspend fun recalculate(
        request: ProjectionRequest,
        reader: OptimisticDecisions.Reader,
    ): ScheduleSnapshot {
        val day = request.day
        val active = request.active
        val horizon = day.date.plusDays(request.horizonDays)
        val activeProgramIds = active.runSkeletons.mapTo(mutableSetOf()) { it.first.programId }
        projectionCache.keys.retainAll(activeProgramIds)
        val decisionIds = mutableMapOf<String, Set<String>>()
        val projections =
            active.runSkeletons.mapNotNull { (row, skeleton) ->
                yield()
                val run = row.toRunOrNull() ?: return@mapNotNull null
                if (skeleton == null) {
                    projectionCache.remove(row.programId)
                    return@mapNotNull null
                }
                val runPerformed =
                    active.performed.filter {
                        it.programId == run.programId && it.occurrence?.runId == run.id
                    }
                val storedRows = active.decisionsByRun[run.id].orEmpty()
                val decisions = decisionsWithOverlay(storedRows, request.pending.filter { it.runId == run.id })
                decisionIds[run.id] = decisions.mapTo(mutableSetOf(), Decision::id)
                project(ProjectionInputs(skeleton, run, day.date, horizon, day.zone, decisions, runPerformed))
            }
        optimistic.acknowledge(reader, request.pending, active.decisionsByRun)
        optimistic.dropInactive(request.pending, active.runSkeletons.mapTo(mutableSetOf()) { it.first.runId })
        return ScheduleSnapshot(day, projections, decisionIdsByRun = decisionIds)
    }

    private suspend fun project(inputs: ProjectionInputs): Projection {
        val programId = inputs.run.programId
        projectionCache[programId]?.takeIf { it.reaches(inputs) }?.let { return it.projection }
        // Cancelling turns into a thread interrupt, which the walk looks for.
        return runInterruptible {
            calculateProjection(
                inputs.skeleton,
                inputs.run,
                inputs.today,
                inputs.horizon,
                inputs.zone,
                inputs.decisions,
                inputs.performed,
            )
        }.also { projectionCache[programId] = CachedProjection(inputs, it) }
    }

    private data class ActiveScheduleInputs(
        val runSkeletons: List<Pair<CurrentProgramRunRow, ScheduleSkeleton?>>,
        val decisionsByRun: Map<String, List<ScheduleDecisionEntity>>,
        val performed: List<Performed>,
    )

    private data class DeferredSkeletons(
        val initialized: Boolean = false,
        val applied: List<Pair<CurrentProgramRunRow, ScheduleSkeleton?>> = emptyList(),
    )

    private data class ProjectionRequest(
        val day: ScheduleDay,
        val active: ActiveScheduleInputs,
        val pending: List<PendingScheduleMutation>,
        val horizonDays: Long,
    )

    private data class SharedSnapshot(
        val horizonDays: Long,
        val snapshot: ScheduleSnapshot,
    )

    private data class ProjectionInputs(
        val skeleton: ScheduleSkeleton,
        val run: ProgramRun,
        val today: LocalDate,
        val horizon: LocalDate,
        val zone: ZoneId,
        val decisions: List<Decision>,
        val performed: List<Performed>,
    )

    private data class CachedProjection(
        val inputs: ProjectionInputs,
        val projection: Projection,
    ) {
        fun reaches(wanted: ProjectionInputs): Boolean =
            !inputs.horizon.isBefore(wanted.horizon) && inputs.copy(horizon = wanted.horizon) == wanted
    }

    private fun CurrentProgramRunRow.toRunOrNull(): ProgramRun? =
        runCatching {
            require(startDay in MIN_SCHEDULE_EPOCH_DAY..MAX_SCHEDULE_EPOCH_DAY)
            ProgramRun(
                id = runId,
                programId = programId,
                createdAt = Instant.ofEpochMilli(runCreatedAt),
                startDay = LocalDate.ofEpochDay(startDay),
            )
        }.getOrNull()

    private companion object {
        const val MIN_SCHEDULE_EPOCH_DAY = 0L
        const val MAX_SCHEDULE_EPOCH_DAY = 2_932_896L
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}

internal typealias ProjectionCalculator =
    (
        skeleton: ScheduleSkeleton,
        run: ProgramRun,
        today: LocalDate,
        horizon: LocalDate,
        zone: ZoneId,
        decisions: List<Decision>,
        performed: List<Performed>,
    ) -> Projection

private fun projectSchedule(
    skeleton: ScheduleSkeleton,
    run: ProgramRun,
    today: LocalDate,
    horizon: LocalDate,
    zone: ZoneId,
    decisions: List<Decision>,
    performed: List<Performed>,
) = ScheduleProjector.project(skeleton, run, today, horizon, zone, decisions, performed)
