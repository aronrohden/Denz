package dk.rohden.denz.data.workout

import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.domain.workout.MarkReviewed
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit
import javax.inject.Inject

/** An auto-finished workout whose note is still to be reviewed. */
data class PendingReview(
    val workoutId: String,
    val name: String,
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
        /** The stored workout [id], to show and to edit. */
        fun open(id: String): LoggedWorkout = LoggedWorkout(database, writer, clock, id)

        /** When the latest finished workout ended, however it was finished; null while there is none. */
        fun observeLatestFinishedAt(): Flow<Instant?> =
            database
                .workoutDao()
                .observeLatestFinishedAt()
                .map { it?.let(Instant::ofEpochMilli) }
                .distinctUntilChanged()

        /** Newest first. */
        fun observePendingReviews(): Flow<List<PendingReview>> =
            database
                .abandonedWorkoutDao()
                .observePendingReviews()
                .map { logs -> logs.map { PendingReview(it.id, it.name, it.reviewCount) } }
                .distinctUntilChanged()

        /** The result is false when the write was rejected. */
        fun markReviewed(id: String): Deferred<Boolean> =
            writer.write(id, MarkReviewed(), clock.instant().truncatedTo(ChronoUnit.MILLIS), writer.nextSequence())
    }
