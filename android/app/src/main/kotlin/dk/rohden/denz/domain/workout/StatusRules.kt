package dk.rohden.denz.domain.workout

import dk.rohden.denz.domain.program.SetKind

/** A set's status as shown; current is derived and never stored. */
enum class SetProgress { PENDING, CURRENT, COMPLETED, SKIPPED }

enum class ExerciseStatus { PENDING, CURRENT, COMPLETED, PARTIAL, SKIPPED }

object StatusRules {
    fun set(
        set: WorkoutSet,
        currentSetId: String?,
    ): SetProgress =
        when {
            set.status == SetStatus.Known.COMPLETED -> SetProgress.COMPLETED
            set.status == SetStatus.Known.SKIPPED -> SetProgress.SKIPPED
            set.id == currentSetId -> SetProgress.CURRENT
            else -> SetProgress.PENDING
        }

    /** Warm-ups count only for an exercise that has nothing else. */
    fun exercise(
        exercise: WorkoutExercise,
        currentEntryId: String?,
    ): ExerciseStatus {
        val sets = exercise.sets.filter { it.kind != SetKind.Known.WARMUP }.ifEmpty { exercise.sets }
        val completed = sets.count { it.status == SetStatus.Known.COMPLETED }
        return when {
            exercise.id == currentEntryId -> ExerciseStatus.CURRENT
            sets.isEmpty() -> ExerciseStatus.PENDING
            completed == sets.size -> ExerciseStatus.COMPLETED
            completed > 0 -> ExerciseStatus.PARTIAL
            sets.all { it.status == SetStatus.Known.SKIPPED } -> ExerciseStatus.SKIPPED
            else -> ExerciseStatus.PENDING
        }
    }
}
