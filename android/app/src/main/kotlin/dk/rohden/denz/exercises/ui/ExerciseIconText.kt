package dk.rohden.denz.exercises.ui

import androidx.annotation.StringRes
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.domain.exercise.ExerciseIcon

internal val ExerciseIcon.denzIcon: DenzIcons
    get() =
        when (this) {
            ExerciseIcon.REPS_WEIGHT -> DenzIcons.ExerciseRepsWeight
            ExerciseIcon.REPS -> DenzIcons.ExerciseReps
            ExerciseIcon.DURATION -> DenzIcons.ExerciseDuration
            ExerciseIcon.DISTANCE -> DenzIcons.ExerciseDistance
            ExerciseIcon.DISTANCE_DURATION -> DenzIcons.ExerciseDistanceDuration
            ExerciseIcon.WEIGHT_DISTANCE -> DenzIcons.ExerciseWeightDistance
            ExerciseIcon.CYCLING -> DenzIcons.ExerciseCycling
            ExerciseIcon.ROWING -> DenzIcons.ExerciseRowing
            ExerciseIcon.GYMNASTICS -> DenzIcons.ExerciseGymnastics
            ExerciseIcon.BODY -> DenzIcons.ExerciseBody
            ExerciseIcon.STRETCHING -> DenzIcons.ExerciseStretching
            ExerciseIcon.KETTLEBELL -> DenzIcons.ExerciseKettlebell
        }

@get:StringRes
internal val ExerciseIcon.labelResourceId: Int
    get() =
        when (this) {
            ExerciseIcon.REPS_WEIGHT -> R.string.exercise_icon_reps_weight
            ExerciseIcon.REPS -> R.string.exercise_icon_reps
            ExerciseIcon.DURATION -> R.string.exercise_icon_duration
            ExerciseIcon.DISTANCE -> R.string.exercise_icon_distance
            ExerciseIcon.DISTANCE_DURATION -> R.string.exercise_icon_distance_duration
            ExerciseIcon.WEIGHT_DISTANCE -> R.string.exercise_icon_weight_distance
            ExerciseIcon.CYCLING -> R.string.exercise_icon_cycling
            ExerciseIcon.ROWING -> R.string.exercise_icon_rowing
            ExerciseIcon.GYMNASTICS -> R.string.exercise_icon_gymnastics
            ExerciseIcon.BODY -> R.string.exercise_icon_body
            ExerciseIcon.STRETCHING -> R.string.exercise_icon_stretching
            ExerciseIcon.KETTLEBELL -> R.string.exercise_icon_kettlebell
        }
