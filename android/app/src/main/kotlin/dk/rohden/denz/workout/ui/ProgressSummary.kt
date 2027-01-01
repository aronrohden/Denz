package dk.rohden.denz.workout.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R
import dk.rohden.denz.domain.workout.ExerciseStatus

/** How far the workout is, and which exercise is current. */
@Composable
internal fun progressSummary(exercises: List<WorkoutExerciseModel>): String {
    val counts = exercises.groupingBy { it.status }.eachCount()
    val summary =
        stringResource(
            R.string.workout_progress_summary,
            counts[ExerciseStatus.COMPLETED] ?: 0,
            counts[ExerciseStatus.PARTIAL] ?: 0,
            counts[ExerciseStatus.SKIPPED] ?: 0,
            counts[ExerciseStatus.PENDING] ?: 0,
        )
    val current = exercises.firstOrNull { it.status == ExerciseStatus.CURRENT } ?: return summary
    val name = current.name?.full ?: stringResource(R.string.workout_exercise_missing)
    return stringResource(R.string.workout_progress_current, summary, name)
}
