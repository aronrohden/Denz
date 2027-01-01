package dk.rohden.denz.notifications

import android.content.Context
import dk.rohden.denz.R
import dk.rohden.denz.data.masterdata.Exercise
import dk.rohden.denz.domain.workout.WorkoutExercise

/** The full name of what [entry] is done on, as it may go into a notification. Null when the exercise is gone. */
internal fun entryName(
    entry: WorkoutExercise,
    exercises: List<Exercise>,
): String? {
    val exercise = exercises.firstOrNull { it.id == entry.exerciseId }
    val name = exercise?.options?.firstOrNull { it.id == entry.optionId }?.name ?: exercise?.name
    return name?.let { notificationName(it.full) }
}

/** "Barbell Chest Press · Set 2 of 3". [number] is among the working sets, and null for a warm-up. */
internal fun Context.setLine(
    exerciseName: String?,
    number: Int?,
    workingSets: Int,
): String {
    val position =
        if (number == null) {
            getString(R.string.workout_warmup)
        } else {
            getString(R.string.workout_rest_set_of, number, workingSets)
        }
    return listOf(exerciseName ?: getString(R.string.workout_exercise_missing), position)
        .joinToString(getString(R.string.workout_value_separator))
}
