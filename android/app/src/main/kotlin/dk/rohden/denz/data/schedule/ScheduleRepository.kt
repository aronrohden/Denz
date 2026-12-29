package dk.rohden.denz.data.schedule

import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.program.ProgramRepository
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.schedule.Performed
import dk.rohden.denz.domain.schedule.ProgramRun
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.domain.schedule.ScheduleProjector
import dk.rohden.denz.domain.schedule.ScheduleSkeleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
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
)

const val DEFAULT_SCHEDULE_HORIZON_DAYS = 400L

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

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeProjections(horizonDays: Long): Flow<ScheduleSnapshot> =
        combine(ticker.today, observeActiveInputs()) { day, active -> day to active }
            .conflate()
            .mapLatest { (day, active) ->
                recalculationMutex.lock()
                try {
                    withContext(calculationDispatcher) { recalculate(day, active, horizonDays) }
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
                        combine(sources) { values -> runs.zip(values) }
                    }
                combine(
                    skeletons,
                    workoutLogging
                        .observePerformed(runs.mapTo(mutableSetOf()) { it.runId })
                        .distinctUntilChanged(),
                ) { runSkeletons, performed -> ActiveScheduleInputs(runSkeletons, performed) }
            }.distinctUntilChanged()

    private suspend fun recalculate(
        day: ScheduleDay,
        active: ActiveScheduleInputs,
        horizonDays: Long,
    ): ScheduleSnapshot {
        val horizon = day.date.plusDays(horizonDays.coerceIn(1, MAX_HORIZON_DAYS))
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
                project(ProjectionInputs(skeleton, run, day.date, horizon, day.zone, runPerformed))
            }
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
            inputs.performed,
        ).also { projectionCache[programId] = CachedProjection(inputs, it) }
    }

    private data class ActiveScheduleInputs(
        val runSkeletons: List<Pair<CurrentProgramRunRow, ScheduleSkeleton?>>,
        val performed: List<Performed>,
    )

    private data class ProjectionInputs(
        val skeleton: ScheduleSkeleton,
        val run: ProgramRun,
        val today: LocalDate,
        val horizon: LocalDate,
        val zone: ZoneId,
        val performed: List<Performed>,
    )

    private data class CachedProjection(
        val inputs: ProjectionInputs,
        val projection: Projection,
    )

    private fun CurrentProgramRunRow.toRunOrNull(): ProgramRun? =
        runCatching {
            ProgramRun(
                id = runId,
                programId = programId,
                createdAt = Instant.ofEpochMilli(runCreatedAt),
                startDay = LocalDate.ofEpochDay(startDay),
            )
        }.getOrNull()

    private companion object {
        const val MAX_HORIZON_DAYS = 3_652L
    }
}

internal typealias ProjectionCalculator =
    (
        skeleton: ScheduleSkeleton,
        run: ProgramRun,
        today: LocalDate,
        horizon: LocalDate,
        zone: ZoneId,
        performed: List<Performed>,
    ) -> Projection

private fun projectSchedule(
    skeleton: ScheduleSkeleton,
    run: ProgramRun,
    today: LocalDate,
    horizon: LocalDate,
    zone: ZoneId,
    performed: List<Performed>,
) = ScheduleProjector.project(skeleton, run, today, horizon, zone, performed = performed)
