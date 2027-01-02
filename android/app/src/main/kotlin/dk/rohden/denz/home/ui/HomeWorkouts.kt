package dk.rohden.denz.home.ui

import dk.rohden.denz.data.masterdata.Exercise
import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.data.timer.RestTimerController
import dk.rohden.denz.data.workout.ActiveWorkoutStore
import dk.rohden.denz.data.workout.PendingReview
import dk.rohden.denz.data.workout.WorkoutRepository
import dk.rohden.denz.data.workout.WorkoutStarter
import dk.rohden.denz.domain.timer.RestTimer
import dk.rohden.denz.domain.workout.ActiveWorkoutSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Duration
import java.time.Instant
import javax.inject.Inject

internal interface HomeWorkouts {
    /** Emits only once it is known whether this install has a live workout. */
    fun observeActive(): Flow<ActiveWorkoutSnapshot?>

    fun observeRest(): Flow<RestTimer?>

    /** Archived exercises too. */
    fun observeExercises(ids: Set<String>): Flow<List<Exercise>>

    /** Newest first. */
    fun observePendingReviews(): Flow<List<PendingReview>>

    /** The result is false when the write was rejected. */
    fun markReviewed(workoutId: String): Deferred<Boolean>

    fun elapsedMillis(startedAt: Instant): Long

    fun restMillisLeft(timer: RestTimer): Long

    /** The new workout's id, or null when it was refused. */
    suspend fun startQuick(): String?
}

internal class StoreHomeWorkouts
    @Inject
    constructor(
        private val store: ActiveWorkoutStore,
        private val starter: WorkoutStarter,
        private val rest: RestTimerController,
        private val exercises: ExerciseRepository,
        private val workouts: WorkoutRepository,
        private val clock: Clock,
    ) : HomeWorkouts {
        override fun observeActive(): Flow<ActiveWorkoutSnapshot?> =
            flow {
                store.ensureLoaded()
                emitAll(store.active)
            }

        override fun observeRest(): Flow<RestTimer?> = rest.state

        override fun observeExercises(ids: Set<String>): Flow<List<Exercise>> = exercises.observeByIds(ids)

        override fun observePendingReviews(): Flow<List<PendingReview>> = workouts.observePendingReviews()

        override fun markReviewed(workoutId: String): Deferred<Boolean> = workouts.markReviewed(workoutId)

        override fun elapsedMillis(startedAt: Instant): Long =
            Duration.between(startedAt, clock.instant()).toMillis().coerceAtLeast(0)

        override fun restMillisLeft(timer: RestTimer): Long = rest.millisLeft(timer)

        override suspend fun startQuick(): String? = starter.startQuick()
    }

/** The card of the live workout, null while there is none. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun HomeWorkouts.activeCard(): Flow<ActiveWorkoutModel?> =
    observeActive()
        .distinctUntilChanged()
        .flatMapLatest { active ->
            if (active == null) {
                flowOf(null)
            } else {
                val entry = HomeMapper.currentEntry(active)
                val known =
                    entry?.let { observeExercises(setOf(it.exerciseId)).catch { emit(emptyList()) } }
                        ?: flowOf(emptyList())
                known.map { HomeMapper.activeWorkout(active, it) }
            }
        }.combine(observeRest()) { card, rest ->
            card?.copy(rest = rest?.takeIf { it.workoutId == card.workoutId })
        }

/** The review notes. A reviewed one is hidden at once, and is back if that cannot be stored. */
internal class HomeReviews(
    private val workouts: HomeWorkouts,
    private val scope: CoroutineScope,
) {
    private val hidden = MutableStateFlow(emptySet<String>())
    private val failed = MutableStateFlow(false)

    /** Newest first. */
    val notes: Flow<List<PendingReview>> =
        combine(workouts.observePendingReviews(), hidden) { reviews, ids ->
            reviews.filterNot { it.workoutId in ids }
        }

    /** True from a rejected write until [writeFailureShown]. */
    val writeFailed: StateFlow<Boolean> = failed.asStateFlow()

    fun markReviewed(workoutId: String) {
        hidden.update { it + workoutId }
        val write = workouts.markReviewed(workoutId)
        scope.launch {
            if (!write.await()) {
                hidden.update { it - workoutId }
                failed.value = true
            }
        }
    }

    fun writeFailureShown() {
        failed.value = false
    }
}
