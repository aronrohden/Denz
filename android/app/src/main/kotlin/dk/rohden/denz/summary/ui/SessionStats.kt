package dk.rohden.denz.summary.ui

import androidx.compose.runtime.Immutable
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.workout.ExerciseStatus
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.StatusRules
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutRules
import dk.rohden.denz.domain.workout.WorkoutState
import java.time.Duration

/** What was done in a workout. An exercise is done when one of its working sets is. */
@Immutable
data class SessionStats(
    val durationMinutes: Long? = null,
    val exercisesDone: Int = 0,
    /** The status of each exercise, one added twice counting twice. */
    val statuses: List<ExerciseStatus> = emptyList(),
    val setsDone: Int = 0,
    val sets: Int = 0,
    /** Whether any set at all, warm-ups too, was completed. */
    val anyCompleted: Boolean = false,
)

internal fun sessionStats(workout: Workout): SessionStats {
    val working = workout.exercises.map { entry -> entry.sets.filter { it.kind == SetKind.Known.WORKING } }
    return SessionStats(
        durationMinutes = duration(workout)?.takeUnless { it.isNegative }?.toMinutes(),
        exercisesDone = working.count { sets -> sets.any { it.status == SetStatus.Known.COMPLETED } },
        statuses = workout.exercises.map { StatusRules.exercise(it, currentEntryId = null) },
        setsDone = working.sumOf { sets -> sets.count { it.status == SetStatus.Known.COMPLETED } },
        sets = working.sumOf { it.size },
        anyCompleted = workout.exercises.any { it.hasCompleted },
    )
}

/** The distance covered in metres. Every completed set counts, warm-ups too, as for the volume. */
internal fun totalDistanceM(workout: Workout): Double =
    workout.exercises
        .flatMap { it.sets }
        .filter { it.status == SetStatus.Known.COMPLETED && WorkoutRules.isValid(it.values) }
        .sumOf { it.values.distanceM ?: 0.0 }

// An auto-finish comes long after the training, which ended with its last set.
private fun duration(workout: Workout): Duration? {
    val lastSet =
        if (workout.state == WorkoutState.Known.AUTO_FINISHED) {
            workout.exercises
                .flatMap { it.sets }
                .mapNotNull { it.completedAt }
                .maxOrNull()
        } else {
            null
        }
    return (lastSet ?: workout.finishedAt)?.let { Duration.between(workout.startedAt, it) }
}
