package dk.rohden.denz.data.records

import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.masterdata.Exercise
import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.data.user.toUserPreferences
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.exercise.DEFAULT_PB_MIN_REPS
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.exercise.effectivePbThreshold
import dk.rohden.denz.domain.records.RecordKey
import dk.rohden.denz.domain.records.RecordSet
import dk.rohden.denz.domain.records.RecordSetup
import dk.rohden.denz.domain.records.RecordTimeline
import dk.rohden.denz.domain.records.SessionRecords
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutRules
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.yield
import javax.inject.Inject
import javax.inject.Singleton

private const val PARALLELISM = 2

/**
 * The records of the finished workouts, worked out from the logs and never stored. What is worked out for an observed
 * [RecordKey] is kept until nothing observes it.
 */
@Singleton
class RecordsRepository
    @Inject
    constructor(
        private val database: DenzDatabase,
        private val exercises: ExerciseRepository,
        @DefaultDispatcher dispatcher: CoroutineDispatcher,
    ) {
        private val dispatcher = dispatcher.limitedParallelism(PARALLELISM)

        // Guarded by itself.
        private val memos = mutableMapOf<RecordKey, Memo>()

        // What each observer has left to work out again. Guarded by [memos].
        private val refolds = mutableMapOf<Any, RecomputeStatus.Running>()
        private val recompute = MutableStateFlow<RecomputeStatus>(RecomputeStatus.Idle)

        /** Running while records that were already worked out wait to be worked out again. */
        val status: StateFlow<RecomputeStatus> = recompute.asStateFlow()

        /** A timeline for each of [keys], also for those without records, following the logs and the exercises. */
        @OptIn(ExperimentalCoroutinesApi::class)
        fun observeTimelines(keys: Set<RecordKey>): Flow<Map<RecordKey, RecordTimeline>> {
            if (keys.isEmpty()) return flowOf(emptyMap())
            val exerciseIds = keys.mapTo(mutableSetOf()) { it.exerciseId }
            return flow {
                val observer = Any()
                retain(keys)
                try {
                    emitAll(
                        combine(
                            database.recordDao().observeSets(exerciseIds),
                            exercises.observeByIds(exerciseIds),
                            defaultMinReps(),
                        ) { rows, library, defaultReps -> inputs(keys, rows, library, defaultReps) }
                            // Newer input starts over, keeping what is already worked out.
                            .mapLatest { timelines(observer, it) },
                    )
                } finally {
                    release(keys)
                    report(observer, null)
                }
            }.distinctUntilChanged().flowOn(dispatcher)
        }

        /** The new records of the finished workout [workoutId], in the order of its exercises. */
        @OptIn(ExperimentalCoroutinesApi::class)
        fun observeSessionRecords(workoutId: String): Flow<SessionRecords> =
            database
                .recordDao()
                .observeKeys(workoutId)
                .map { it.toSet() }
                .distinctUntilChanged()
                .flatMapLatest(::observeTimelines)
                .map { SessionRecords.of(workoutId, it.values) }
                .distinctUntilChanged()
                .flowOn(dispatcher)

        private fun defaultMinReps(): Flow<Int> =
            database.userPreferencesDao().observeLive().map {
                it?.toUserPreferences()?.pbMinRepsDefault ?: DEFAULT_PB_MIN_REPS
            }

        private fun inputs(
            keys: Set<RecordKey>,
            rows: List<RecordRow>,
            library: List<Exercise>,
            defaultReps: Int,
        ): Map<RecordKey, Input> {
            val sets =
                rows.groupBy({ RecordKey(it.exerciseId, it.optionId) }, { it.toRecordSet() })
            val byId = library.associateBy { it.id }
            return keys.associateWith { key ->
                Input(sets[key].orEmpty().filterNotNull(), byId[key.exerciseId]?.setup(key.optionId, defaultReps))
            }
        }

        private suspend fun timelines(
            observer: Any,
            inputs: Map<RecordKey, Input>,
        ): Map<RecordKey, RecordTimeline> {
            val outdated = synchronized(memos) { inputs.filter { memos.getValue(it.key).isOutdatedBy(it.value) }.keys }
            var done = 0

            fun progress() = report(observer, RecomputeStatus.Running(done, outdated.size).takeIf { done < it.total })
            progress()
            return inputs.mapValues { (key, input) ->
                yield()
                timeline(key, input).also {
                    if (key in outdated) {
                        done++
                        progress()
                    }
                }
            }
        }

        private fun timeline(
            key: RecordKey,
            input: Input,
        ): RecordTimeline =
            synchronized(memos) {
                val memo = memos.getValue(key)
                memo.timeline?.takeUnless { memo.isOutdatedBy(input) }
                    ?: RecordTimeline.fold(key, input.sets, input.setup).also {
                        memo.sets = input.sets
                        memo.timeline = it
                    }
            }

        private fun report(
            observer: Any,
            running: RecomputeStatus.Running?,
        ) = synchronized(memos) {
            if (running == null) refolds.remove(observer) else refolds[observer] = running
            recompute.value =
                if (refolds.isEmpty()) {
                    RecomputeStatus.Idle
                } else {
                    RecomputeStatus.Running(refolds.values.sumOf { it.done }, refolds.values.sumOf { it.total })
                }
        }

        private fun retain(keys: Set<RecordKey>) =
            synchronized(memos) { keys.forEach { memos.getOrPut(it, ::Memo).observers++ } }

        private fun release(keys: Set<RecordKey>) =
            synchronized(memos) { keys.forEach { if (--memos.getValue(it).observers == 0) memos.remove(it) } }

        private class Input(
            val sets: List<RecordSet>,
            val setup: RecordSetup?,
        )

        private class Memo {
            var observers = 0
            var sets: List<RecordSet> = emptyList()
            var timeline: RecordTimeline? = null

            /** False before the first time, which shows nothing that could be out of date. */
            fun isOutdatedBy(input: Input) = timeline?.let { sets != input.sets || it.setup != input.setup } == true
        }
    }

/** Null when the exercise has no such option. */
private fun Exercise.setup(
    optionId: String?,
    defaultReps: Int,
): RecordSetup? {
    if (optionId == null) {
        return RecordSetup(
            trackingType,
            WeightConvention.fromCode(WorkoutExercise.NO_CODE),
            effectivePbThreshold(trackingType, ownReps = null, ownDistanceM = null, defaultReps),
        )
    }
    return options.firstOrNull { it.id == optionId }?.let { RecordSetup(trackingType, it.convention, it.pbThreshold) }
}

/** Null when a value is out of range, which leaves the set out. */
private fun RecordRow.toRecordSet(): RecordSet? =
    RecordSet(
        setId = setId,
        workoutId = workoutId,
        startedAt = startedAt,
        completedAt = completedAt,
        entryPosition = entryPosition,
        setPosition = setPosition,
        trackingType = TrackingType.fromCode(trackingType),
        convention = WeightConvention.fromCode(convention),
        reps = reps,
        weightKg = weightKg,
        durationSeconds = durationSeconds,
        distanceM = distanceM,
    ).takeIf { WorkoutRules.isValid(SetValues(reps, weightKg, durationSeconds, distanceM)) }
