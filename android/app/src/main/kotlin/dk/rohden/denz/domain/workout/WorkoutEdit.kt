package dk.rohden.denz.domain.workout

import java.time.Instant

/**
 * One action on a workout. [apply] is pure, so it can be replayed on a newer stored state, and an edit that no longer
 * fits the workout changes nothing. [inverse] is computed from the workout before the edit.
 */
sealed class WorkoutEdit {
    /** Whether this is a logging action, which moves the last activity. */
    internal open val isActivity: Boolean get() = true

    /** Whether the edit is allowed on a workout in an unknown state or a discarded one. */
    internal open val changesAnyWorkout: Boolean get() = false

    fun apply(
        workout: Workout,
        now: Instant,
    ): Workout {
        if (!fits(workout)) return workout
        val changed = change(workout, now)
        return if (isActivity) changed.copy(lastActivityAt = now) else changed
    }

    fun inverse(before: Workout): WorkoutEdit = if (fits(before)) revert(before) else NoChange

    private fun fits(workout: Workout): Boolean =
        (changesAnyWorkout || (!workout.readOnly && workout.discardedAt == null)) && applies(workout)

    internal abstract fun applies(workout: Workout): Boolean

    internal abstract fun change(
        workout: Workout,
        now: Instant,
    ): Workout

    internal abstract fun revert(before: Workout): WorkoutEdit
}

/** The stored pointer to the current exercise, wrapped so that "no pointer" can be restored too. */
data class CurrentPointer(
    val exerciseEntryId: String?,
)

/** What an edit leaves behind when it did not fit the workout. */
data object NoChange : WorkoutEdit() {
    override fun applies(workout: Workout) = false

    override fun change(
        workout: Workout,
        now: Instant,
    ) = workout

    override fun revert(before: Workout) = this
}

internal val Workout.pointer: CurrentPointer get() = CurrentPointer(currentExerciseId)

internal fun Workout.editableSet(setId: String): WorkoutSet? {
    val entry = entryOfSet(setId) ?: return null
    return set(setId)?.takeUnless { entry.readOnly || it.readOnly }
}

/** Skipping changes no value, so it also fits the sets of an exercise that cannot be read. */
internal fun Workout.skippableSet(setId: String): WorkoutSet? = set(setId)?.takeUnless { it.readOnly }

internal fun Workout.editableExercise(entryId: String): WorkoutExercise? = exercise(entryId)?.takeUnless { it.readOnly }

internal fun Workout.updateExercise(
    entryId: String,
    transform: (WorkoutExercise) -> WorkoutExercise,
): Workout = copy(exercises = exercises.map { if (it.id == entryId) transform(it) else it })

internal fun Workout.updateSets(
    setIds: Set<String>,
    transform: (WorkoutSet) -> WorkoutSet,
): Workout =
    copy(
        exercises =
            exercises.map { entry ->
                if (entry.sets.none { it.id in setIds }) {
                    entry
                } else {
                    entry.copy(sets = entry.sets.map { if (it.id in setIds) transform(it) else it })
                }
            },
    )

internal fun Workout.pointingAt(pointer: CurrentPointer): Workout = copy(currentExerciseId = pointer.exerciseEntryId)

/** Stays on [entryId] while it has pending sets, else moves on by [CurrentRules]. Only an active workout moves. */
internal fun Workout.advancedFrom(entryId: String): Workout =
    if (state == WorkoutState.Known.ACTIVE) {
        copy(currentExerciseId = CurrentRules.currentExercise(copy(currentExerciseId = entryId))?.id)
    } else {
        this
    }

internal fun Workout.isCurrent(entryId: String): Boolean = CurrentRules.currentExercise(this)?.id == entryId
