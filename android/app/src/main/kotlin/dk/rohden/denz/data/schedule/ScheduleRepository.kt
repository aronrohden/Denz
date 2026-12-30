package dk.rohden.denz.data.schedule

import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.program.ProgramRepository
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.schedule.Decision
import dk.rohden.denz.domain.schedule.Performed
import dk.rohden.denz.domain.schedule.ProgramRun
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.domain.schedule.ProjectionEntry
import dk.rohden.denz.domain.schedule.ScheduleProjector
import dk.rohden.denz.domain.schedule.ScheduleSkeleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

data class ScheduleSnapshot(
    val today: ScheduleDay,
    val projections: List<Projection>,
    val performed: List<Performed> = emptyList(),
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
) : ScheduleSource {
    @Inject
    constructor(
        database: DenzDatabase,
        programs: ProgramRepository,
        ticker: DayTicker,
        workoutLogging: WorkoutLoggingBridge,
        @DefaultDispatcher dispatcher: CoroutineDispatcher,
    ) : this(database, programs, ticker, workoutLogging, dispatcher, ::projectSchedule)

    private val calculationDispatcher = dispatcher.limitedParallelism(1)
    private val recalculationMutex = Mutex()
    private val projectionCache = mutableMapOf<String, CachedProjection>()
    private val optimisticMutations = MutableStateFlow<List<PendingScheduleMutation>>(emptyList())
    private val nextMutationId = AtomicLong()

    internal fun addOptimisticMutation(
        programId: String,
        runId: String,
        additions: List<Decision> = emptyList(),
        tombstoneIds: Set<String> = emptySet(),
    ): Long {
        val id = nextMutationId.incrementAndGet()
        val expected = additions.associate { it.id to true } + tombstoneIds.associateWith { false }
        optimisticMutations.update {
            it + PendingScheduleMutation(id, programId, runId, additions, tombstoneIds, expected)
        }
        return id
    }

    internal fun finishOptimisticMutation(
        mutationId: Long,
        committed: Boolean,
    ) {
        optimisticMutations.update { mutations ->
            mutations.mapNotNull { mutation ->
                when {
                    mutation.id != mutationId -> mutation
                    !committed -> null
                    else -> mutation.copy(committed = true)
                }
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeProjections(horizonDays: Long): Flow<ScheduleSnapshot> =
        combine(ticker.today, observeActiveInputs(), optimisticMutations) { day, active, pending ->
            ProjectionRequest(day, active, pending)
        }.conflate()
            .mapLatest { request ->
                recalculationMutex.lock()
                try {
                    withContext(calculationDispatcher) { recalculate(request, horizonDays) }
                } finally {
                    recalculationMutex.unlock()
                }
            }.distinctUntilChanged()
            .flowOn(calculationDispatcher)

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
                            runs.map { database.scheduleDecisionDao().observeForRun(it.runId).distinctUntilChanged() },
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
        horizonDays: Long,
    ): ScheduleSnapshot {
        val day = request.day
        val active = request.active
        val horizon = day.date.plusDays(horizonDays.coerceIn(1, MAX_SCHEDULE_HORIZON_DAYS))
        val activeProgramIds = active.runSkeletons.mapTo(mutableSetOf()) { it.first.programId }
        projectionCache.keys.retainAll(activeProgramIds)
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
                project(ProjectionInputs(skeleton, run, day.date, horizon, day.zone, decisions, runPerformed))
            }
        acknowledgeCommittedOverlays(request.pending, active.decisionsByRun)
        return ScheduleSnapshot(day, projections)
    }

    private fun project(inputs: ProjectionInputs): Projection {
        val programId = inputs.run.programId
        projectionCache[programId]?.takeIf { it.inputs == inputs }?.let { return it.projection }
        return calculateProjection(
            inputs.skeleton,
            inputs.run,
            inputs.today,
            inputs.horizon,
            inputs.zone,
            inputs.decisions,
            inputs.performed,
        ).also { projectionCache[programId] = CachedProjection(inputs, it) }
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
    )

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

    private fun acknowledgeCommittedOverlays(
        pending: List<PendingScheduleMutation>,
        rowsByRun: Map<String, List<ScheduleDecisionEntity>>,
    ) {
        if (pending.none(PendingScheduleMutation::committed)) return
        val actual = rowsByRun.mapValues { (_, rows) -> rows.associate { it.id to (it.deletedAt == null) } }
        val confirmedIds =
            pending
                .filter { mutation ->
                    mutation.committed &&
                        mutation.expectedLiveState.all { (id, live) ->
                            (actual[mutation.runId]?.get(id) ?: false) ==
                                live
                        }
                }.mapTo(mutableSetOf(), PendingScheduleMutation::id)
        if (confirmedIds.isNotEmpty()) {
            optimisticMutations.update { mutations -> mutations.filterNot { it.id in confirmedIds } }
        }
    }

    private companion object {
        const val MIN_SCHEDULE_EPOCH_DAY = 0L
        const val MAX_SCHEDULE_EPOCH_DAY = 2_932_896L
    }
}

internal data class PendingScheduleMutation(
    val id: Long,
    val programId: String,
    val runId: String,
    val additions: List<Decision>,
    val tombstoneIds: Set<String>,
    val expectedLiveState: Map<String, Boolean>,
    val committed: Boolean = false,
)

private fun decisionsWithOverlay(
    rows: List<ScheduleDecisionEntity>,
    mutations: List<PendingScheduleMutation>,
): List<Decision> {
    val decisions =
        rows
            .filter {
                it.deletedAt == null
            }.mapNotNull { it.toDecisionOrNull() }
            .associateByTo(linkedMapOf()) { it.id }
    mutations.forEach { mutation ->
        mutation.tombstoneIds.forEach(decisions::remove)
        mutation.additions.forEach { decisions[it.id] = it }
    }
    return decisions.values.toList()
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
