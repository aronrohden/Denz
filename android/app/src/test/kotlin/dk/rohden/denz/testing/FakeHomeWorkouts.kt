package dk.rohden.denz.testing

import dk.rohden.denz.data.masterdata.Exercise
import dk.rohden.denz.data.workout.PendingReview
import dk.rohden.denz.domain.timer.RestTimer
import dk.rohden.denz.domain.workout.ActiveWorkoutSnapshot
import dk.rohden.denz.home.ui.HomeWorkouts
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import java.time.Duration
import java.time.Instant

/**
 * Whether a workout is live, which [live] tells once it is not null, what Home reads of it and of the reviews, and the
 * quick starts of Home.
 */
internal class FakeHomeWorkouts(
    live: Boolean? = false,
    reviews: List<PendingReview> = emptyList(),
) : HomeWorkouts {
    val live = MutableStateFlow(live)

    /** The workout while [live] is true. */
    val snapshot = MutableStateFlow(ActiveWorkoutSnapshot("live", "Push", Instant.EPOCH, null, null, emptyList()))
    val rest = MutableStateFlow<RestTimer?>(null)
    val exercises = MutableStateFlow(emptyList<Exercise>())
    val reviews = MutableStateFlow(reviews)
    val reviewed = mutableListOf<String>()

    /** Completes with whether the last review was stored. */
    var reviewWrite = CompletableDeferred<Boolean>()
        private set
    var now: Instant = Instant.EPOCH
    var quickStarts = 0
        private set

    override fun observeActive(): Flow<ActiveWorkoutSnapshot?> =
        combine(live.filterNotNull(), snapshot) { live, workout -> workout.takeIf { live } }

    override fun observeRest(): Flow<RestTimer?> = rest

    override fun observeExercises(ids: Set<String>): Flow<List<Exercise>> =
        exercises.map { known -> known.filter { it.id in ids } }

    override fun observePendingReviews(): Flow<List<PendingReview>> = reviews

    override fun markReviewed(workoutId: String): Deferred<Boolean> {
        reviewed += workoutId
        reviewWrite = CompletableDeferred()
        return reviewWrite
    }

    override fun elapsedMillis(startedAt: Instant): Long = Duration.between(startedAt, now).toMillis()

    override fun restMillisLeft(timer: RestTimer): Long = Duration.between(now, timer.endsAt).toMillis()

    override suspend fun startQuick(): String? {
        if (live.value == true) return null
        quickStarts++
        live.value = true
        return "quick-$quickStarts"
    }
}
