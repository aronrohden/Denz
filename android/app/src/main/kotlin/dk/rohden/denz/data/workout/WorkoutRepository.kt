package dk.rohden.denz.data.workout

import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.domain.workout.MarkReviewed
import dk.rohden.denz.domain.workout.Workout
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.temporal.ChronoUnit
import javax.inject.Inject

/** An auto-finished workout whose note is still to be reviewed. */
data class PendingReview(
    val workoutId: String,
    /** Exercises that had a set skipped by the auto-finish. */
    val skippedExercises: Int,
)

/** Reads stored workouts, and marks them reviewed. */
class WorkoutRepository
    @Inject
    constructor(
        private val database: DenzDatabase,
        private val writer: WorkoutWriter,
        private val clock: Clock,
    ) {
        /** Null once the workout is discarded. */
        fun observe(id: String): Flow<Workout?> =
            database
                .workoutDao()
                .observe(id)
                .map { it?.toWorkout() }
                .distinctUntilChanged()

        /** Newest first. */
        fun observePendingReviews(): Flow<List<PendingReview>> =
            database
                .abandonedWorkoutDao()
                .observePendingReviews()
                .map { logs -> logs.map { PendingReview(it.id, it.reviewCount) } }
                .distinctUntilChanged()

        fun markReviewed(id: String) {
            writer.write(id, MarkReviewed(), clock.instant().truncatedTo(ChronoUnit.MILLIS), writer.nextSequence())
        }
    }
