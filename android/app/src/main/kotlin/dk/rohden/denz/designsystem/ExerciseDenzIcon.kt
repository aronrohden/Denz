package dk.rohden.denz.designsystem

import dk.rohden.denz.domain.exercise.ExerciseIcon

val ExerciseIcon.denzIcon: DenzIcons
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
