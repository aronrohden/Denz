package dk.rohden.denz.data.workout

import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.workout.HistoryKey
import dk.rohden.denz.domain.workout.HistorySummary
import dk.rohden.denz.domain.workout.PerformedSet
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import javax.inject.Inject

/** What finished workouts tell about exercises and their equipment. */
class HistoryReader
    @Inject
    constructor(
        private val database: DenzDatabase,
        @DefaultDispatcher private val dispatcher: CoroutineDispatcher,
    ) {
        /**
         * A summary for each of [keys], also for those never done. It is read once with one query: a query that follows
         * the tables would run again at every set of the running workout.
         */
        fun observe(
            keys: Set<HistoryKey>,
            excludeWorkoutId: String,
        ): Flow<Map<HistoryKey, HistorySummary>> =
            flow {
                val rows =
                    if (keys.isEmpty()) {
                        emptyList()
                    } else {
                        database
                            .historyDao()
                            .findHistory(keys.mapTo(mutableSetOf()) { it.exerciseId }, excludeWorkoutId)
                    }
                val byKey = rows.groupBy({ HistoryKey(it.exerciseId, it.optionId) }, { it.toPerformedSet() })
                emit(keys.associateWith { HistorySummary.of(byKey[it].orEmpty()) })
            }.flowOn(dispatcher)
    }

private fun HistoryRow.toPerformedSet() =
    PerformedSet(
        workoutId = workoutId,
        status = SetStatus.fromCode(status),
        values = SetValues(reps, weightKg, durationSeconds, distanceM),
        targets =
            if (optionId == plannedOptionId) {
                SetValues(targetReps, targetWeightKg, targetDurationSeconds, targetDistanceM)
            } else {
                SetValues()
            },
    )
