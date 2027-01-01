package dk.rohden.denz.workout.ui

import androidx.compose.runtime.Immutable
import dk.rohden.denz.domain.timer.RestTimer
import dk.rohden.denz.domain.workout.SetProgress
import dk.rohden.denz.domain.workout.SetValues

/** The set a rest leads to. */
@Immutable
data class RestNext(
    /** Null when the exercise is gone. */
    val name: String?,
    /** The number among the working sets; null for a warm-up. */
    val setNumber: Int?,
    val workingSets: Int,
    val values: SetValues,
    val assisted: Boolean,
)

@Immutable
data class RestModel(
    val timer: RestTimer,
    /** Null until the workout shows the set after the one that started the rest, and when none is left. */
    val next: RestNext?,
)

internal fun WorkoutUiState.withRest(timer: RestTimer?): WorkoutUiState {
    if (timer == null || gone) return copy(rest = null)
    val exercise = exercises.firstOrNull { it.id == currentExerciseId }
    val next =
        exercise?.sets?.firstOrNull { it.status == SetProgress.CURRENT && it.id != timer.setId }?.let {
            RestNext(exercise.name?.full, it.number, exercise.workingSets, it.values, exercise.assisted)
        }
    return copy(rest = RestModel(timer, next))
}
