package dk.rohden.denz.data.records

import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.masterdata.Exercise
import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.exercise.DEFAULT_PB_MIN_REPS
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.exercise.effectivePbThreshold
import dk.rohden.denz.domain.records.RecordKey
import dk.rohden.denz.domain.records.RecordSet
import dk.rohden.denz.domain.records.RecordSetup
import dk.rohden.denz.domain.records.RecordTimeline
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutRules
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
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

        /** A timeline for each of [keys], also for those without records, following the logs and the exercises. */
        fun observeTimelines(keys: Set<RecordKey>): Flow<Map<RecordKey, RecordTimeline>> {
            if (keys.isEmpty()) return flowOf(emptyMap())
            val exerciseIds = keys.mapTo(mutableSetOf()) { it.exerciseId }
            return flow {
                retain(keys)
                try {
                    emitAll(
                        combine(
                            database.recordDao().observeSets(exerciseIds),
                            exercises.observeByIds(exerciseIds),
                            defaultMinReps(),
                        ) { rows, library, defaultReps -> timelines(keys, rows, library, defaultReps) },
                    )
                } finally {
                    release(keys)
                }
            }.distinctUntilChanged().flowOn(dispatcher)
        }

        private fun defaultMinReps(): Flow<Int> =
            database.userPreferencesDao().observeLive().map { it?.pbMinRepsDefault ?: DEFAULT_PB_MIN_REPS }

        private fun timelines(
            keys: Set<RecordKey>,
            rows: List<RecordRow>,
            library: List<Exercise>,
            defaultReps: Int,
        ): Map<RecordKey, RecordTimeline> {
            val sets =
                rows.groupBy({ RecordKey(it.exerciseId, it.optionId) }, { it.toRecordSet() })
            val byId = library.associateBy { it.id }
            return keys.associateWith { key ->
                val setup = byId[key.exerciseId]?.setup(key.optionId, defaultReps)
                timeline(key, sets[key].orEmpty().filterNotNull(), setup)
            }
        }

        private fun timeline(
            key: RecordKey,
            sets: List<RecordSet>,
            setup: RecordSetup?,
        ): RecordTimeline =
            synchronized(memos) {
                val memo = memos.getValue(key)
                memo.timeline?.takeIf { memo.sets == sets && it.setup == setup }
                    ?: RecordTimeline.fold(key, sets, setup).also {
                        memo.sets = sets
                        memo.timeline = it
                    }
            }

        private fun retain(keys: Set<RecordKey>) =
            synchronized(memos) { keys.forEach { memos.getOrPut(it, ::Memo).observers++ } }

        private fun release(keys: Set<RecordKey>) =
            synchronized(memos) { keys.forEach { if (--memos.getValue(it).observers == 0) memos.remove(it) } }

        private class Memo {
            var observers = 0
            var sets: List<RecordSet> = emptyList()
            var timeline: RecordTimeline? = null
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
