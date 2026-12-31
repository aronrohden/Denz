package dk.rohden.denz.domain.workout

import dk.rohden.denz.domain.program.SetKind
import java.time.Instant

/** The running workout as other features see it: what is done and what is next, by id. */
data class ActiveWorkoutSnapshot(
    val workoutId: String,
    val name: String,
    val startedAt: Instant,
    /** Null once nothing is pending, as is [currentSetId]. */
    val currentExerciseId: String?,
    val currentSetId: String?,
    val exercises: List<SnapshotExercise>,
)

data class SnapshotExercise(
    val entryId: String,
    val exerciseId: String,
    val optionId: String?,
    val status: ExerciseStatus,
    val sets: List<SnapshotSet>,
)

data class SnapshotSet(
    val id: String,
    val kind: SetKind,
    val status: SetStatus,
    val cooldownSeconds: Double?,
)

/** What happened to the running workout, for features that react to it. */
sealed interface WorkoutEvent {
    data class SetCompleted(
        val setId: String,
        val exerciseId: String,
        val cooldownSeconds: Double?,
        val at: Instant,
    ) : WorkoutEvent

    data class SetUndone(
        val setId: String,
    ) : WorkoutEvent

    /** By the user or by an auto-finish rule. */
    data class Finished(
        val workoutId: String,
        val at: Instant,
    ) : WorkoutEvent
}

fun Workout.snapshot(): ActiveWorkoutSnapshot {
    val current = CurrentRules.currentExercise(this)?.id
    return ActiveWorkoutSnapshot(
        workoutId = id,
        name = name,
        startedAt = startedAt,
        currentExerciseId = current,
        currentSetId = CurrentRules.currentSet(this)?.id,
        exercises =
            exercises.map { entry ->
                SnapshotExercise(
                    entryId = entry.id,
                    exerciseId = entry.exerciseId,
                    optionId = entry.optionId,
                    status = StatusRules.exercise(entry, current),
                    sets = entry.sets.map { SnapshotSet(it.id, it.kind, it.status, it.cooldownSeconds) },
                )
            },
    )
}

/** What [edit], made on this workout at [at], tells other features; null when they have nothing to react to. */
fun Workout.event(
    edit: WorkoutEdit,
    at: Instant,
): WorkoutEvent? {
    val after = edit.apply(this, at)
    if (after == this) return null
    return when (edit) {
        is CompleteSet -> {
            val entry = checkNotNull(entryOfSet(edit.setId))
            WorkoutEvent.SetCompleted(edit.setId, entry.exerciseId, set(edit.setId)?.cooldownSeconds, at)
        }

        is UndoComplete -> {
            WorkoutEvent.SetUndone(edit.setId)
        }

        is Finish, is AutoFinish -> {
            WorkoutEvent.Finished(id, after.finishedAt ?: at)
        }

        else -> {
            null
        }
    }
}
