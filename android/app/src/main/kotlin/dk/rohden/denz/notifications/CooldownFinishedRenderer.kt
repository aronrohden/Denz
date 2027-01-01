package dk.rohden.denz.notifications

import android.content.Context
import androidx.lifecycle.Lifecycle
import dagger.hilt.android.qualifiers.ApplicationContext
import dk.rohden.denz.R
import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.data.workout.ActiveWorkoutStore
import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.di.ProcessLifecycle
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.workout.CurrentRules
import dk.rohden.denz.domain.workout.WorkoutEvent
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** The "Rest over" notification of a rest that ended while Denz was not on screen. */
@Singleton
class CooldownFinishedRenderer
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val poster: NotificationPoster,
        private val pendingIntents: DenzPendingIntents,
        private val store: ActiveWorkoutStore,
        private val exercises: ExerciseRepository,
        @ProcessLifecycle private val lifecycle: Lifecycle,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
        /** Removes the notification at the next logged set and when Denz is opened. Call once, on the main thread. */
        fun start() {
            scope.launch(Dispatchers.Main.immediate) {
                store.events.filterIsInstance<WorkoutEvent.SetCompleted>().collect { remove() }
            }
            scope.launch(Dispatchers.Main.immediate) {
                lifecycle.currentStateFlow
                    .map { it.isAtLeast(Lifecycle.State.STARTED) }
                    .distinctUntilChanged()
                    .filter { it }
                    .collect { remove() }
            }
        }

        suspend fun post(workoutId: String) {
            if (onScreen()) return
            val next = nextSet(workoutId)
            poster.post(NotificationCategory.COOLDOWN_FINISHED) {
                title = context.getString(R.string.notification_public_rest_over)
                text = next?.let { context.getString(R.string.workout_rest_next, it) }
                contentIntent = pendingIntents.content(NotificationRoutes.workout(workoutId))
                configure { setAutoCancel(true) }
            }
            // Denz can have been opened while it was being posted.
            if (onScreen()) remove()
        }

        private fun onScreen() = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

        private suspend fun remove() = poster.cancel(NotificationCategory.COOLDOWN_FINISHED)

        /** Null when no set is left. */
        private suspend fun nextSet(workoutId: String): String? {
            val workout = store.workout.value?.takeIf { it.id == workoutId }
            val entry = workout?.let(CurrentRules::currentExercise)
            val set = workout?.let(CurrentRules::currentSet)
            return if (entry == null || set == null) {
                null
            } else {
                listOf(nameOf(entry), positionOf(set, entry))
                    .joinToString(context.getString(R.string.workout_value_separator))
            }
        }

        private suspend fun nameOf(entry: WorkoutExercise): String {
            val exercise = exercises.observeByIds(setOf(entry.exerciseId)).first().firstOrNull()
            val name = exercise?.options?.firstOrNull { it.id == entry.optionId }?.name ?: exercise?.name
            return name?.let { notificationName(it.full) } ?: context.getString(R.string.workout_exercise_missing)
        }

        private fun positionOf(
            set: WorkoutSet,
            entry: WorkoutExercise,
        ): String {
            if (set.kind == SetKind.Known.WARMUP) return context.getString(R.string.workout_warmup)
            val working = entry.sets.filter { it.kind != SetKind.Known.WARMUP }
            val number = working.indexOfFirst { it.id == set.id } + 1
            return context.getString(R.string.workout_rest_set_of, number, working.size)
        }
    }
