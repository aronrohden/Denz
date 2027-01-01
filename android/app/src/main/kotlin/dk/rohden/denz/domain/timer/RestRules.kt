package dk.rohden.denz.domain.timer

import dk.rohden.denz.domain.exercise.DEFAULT_COOLDOWN_SECONDS
import dk.rohden.denz.domain.exercise.cooldownSeconds
import dk.rohden.denz.domain.workout.ActiveWorkoutSnapshot
import dk.rohden.denz.domain.workout.WorkoutEvent

/** What the rest rules need to know of an exercise. */
data class ExerciseRestInfo(
    val cooldownSeconds: Double?,
    val muscleIds: Set<String>,
)

sealed interface RestDecision {
    data class Start(
        val seconds: Int,
    ) : RestDecision

    data object None : RestDecision
}

object RestRules {
    /** The set's own cooldown, else the exercise's current default, else 90 s. 0 means no rest. */
    fun duration(
        setCooldown: Double?,
        exerciseCooldown: Double?,
    ): Int = cooldownSeconds(setCooldown ?: exerciseCooldown ?: DEFAULT_COOLDOWN_SECONDS)

    fun sharesMuscle(
        first: Set<String>,
        second: Set<String>,
    ): Boolean = first.any { it in second }

    /** [after] is the workout with the set completed, [info] is by exercise id. */
    fun decide(
        completed: WorkoutEvent.SetCompleted,
        after: ActiveWorkoutSnapshot,
        info: Map<String, ExerciseRestInfo>,
    ): RestDecision {
        val current =
            after.exercises.firstOrNull { it.entryId == after.currentExerciseId } ?: return RestDecision.None
        val withinExercise = current.sets.any { it.id == completed.setId }
        val rests =
            withinExercise ||
                sharesMuscle(
                    info[completed.exerciseId]?.muscleIds.orEmpty(),
                    info[current.exerciseId]?.muscleIds.orEmpty(),
                )
        val seconds = duration(completed.cooldownSeconds, info[completed.exerciseId]?.cooldownSeconds)
        return if (rests && seconds > 0) RestDecision.Start(seconds) else RestDecision.None
    }
}
