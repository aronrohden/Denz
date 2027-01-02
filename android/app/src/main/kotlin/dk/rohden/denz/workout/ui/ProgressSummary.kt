package dk.rohden.denz.workout.ui

import androidx.compose.runtime.Composable
import dk.rohden.denz.designsystem.progressSummary
import dk.rohden.denz.domain.workout.ExerciseStatus

/** How far the workout is, and which exercise is current. */
@Composable
internal fun progressSummary(exercises: List<WorkoutExerciseModel>): String =
    progressSummary(
        statuses = exercises.map { it.status },
        currentName = exercises.firstOrNull { it.status == ExerciseStatus.CURRENT }?.name?.full,
    )
