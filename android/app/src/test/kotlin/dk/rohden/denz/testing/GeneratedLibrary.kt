package dk.rohden.denz.testing

import dk.rohden.denz.data.masterdata.Exercise
import dk.rohden.denz.data.masterdata.ExerciseLibrary
import dk.rohden.denz.data.masterdata.ExerciseOption
import dk.rohden.denz.data.masterdata.MuscleGroup
import dk.rohden.denz.domain.exercise.ExerciseIcon
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention

/** [count] generated exercises, given out in no particular order. Sorted, they are "Movement 0000" and on. */
fun generatedLibrary(count: Int): ExerciseLibrary {
    val chest = MuscleGroup("chest", "Chest", recoveryHours = 48, archived = false)
    return ExerciseLibrary(
        exercises = (0 until count).map { generatedExercise(it, chest) }.shuffled(java.util.Random(1)),
        muscleGroups = listOf(chest),
    )
}

fun generatedName(index: Int): String = "Movement %04d".format(index)

private fun generatedExercise(
    index: Int,
    muscle: MuscleGroup,
): Exercise {
    val movement = generatedName(index)
    val name = ExerciseName("", movement, movement)
    return Exercise(
        id = "exercise-$index",
        movement = movement,
        variations = emptyList(),
        alternateNames = listOf("Other $index"),
        icon = ExerciseIcon.REPS_WEIGHT,
        pickedIcon = null,
        trackingType = TrackingType.Known.REPS_WEIGHT,
        muscles = listOf(muscle),
        cooldownSeconds = 90,
        archived = false,
        options =
            listOf(
                ExerciseOption(
                    "option-$index",
                    "barbell",
                    WeightConvention.Known.TOTAL_INCL_BAR,
                    0,
                    name,
                    "Barbell",
                ),
            ),
        name = name,
    )
}
