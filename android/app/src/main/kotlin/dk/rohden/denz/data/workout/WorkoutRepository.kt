package dk.rohden.denz.data.workout

import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.domain.workout.Workout
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/** Reads stored workouts. */
class WorkoutRepository
    @Inject
    constructor(
        private val database: DenzDatabase,
    ) {
        /** Null once the workout is discarded. */
        fun observe(id: String): Flow<Workout?> =
            database
                .workoutDao()
                .observe(id)
                .map { it?.toWorkout() }
                .distinctUntilChanged()
    }
