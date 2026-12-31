package dk.rohden.denz.domain.workout

import dk.rohden.denz.domain.program.SetKind
import java.time.Instant

data class CompleteSet(
    val setId: String,
    val values: SetValues,
    val completedAt: Instant? = null,
    val pointer: CurrentPointer? = null,
) : WorkoutEdit() {
    override fun applies(workout: Workout) =
        workout.editableSet(setId)?.status == SetStatus.Known.PENDING && WorkoutRules.isValid(values)

    override fun change(
        workout: Workout,
        now: Instant,
    ): Workout {
        val entryId = checkNotNull(workout.entryOfSet(setId)).id
        val changed =
            workout.updateSets(setOf(setId)) {
                it.copy(status = SetStatus.Known.COMPLETED, values = values, completedAt = completedAt ?: now)
            }
        return pointer?.let(changed::pointingAt) ?: changed.advancedFrom(entryId)
    }

    /** The logged values stay on the set, which becomes current again. */
    override fun revert(before: Workout) = UndoComplete(setId, before.pointer)
}

data class UndoComplete(
    val setId: String,
    val pointer: CurrentPointer? = null,
) : WorkoutEdit() {
    override fun applies(workout: Workout) = workout.editableSet(setId)?.status == SetStatus.Known.COMPLETED

    override fun change(
        workout: Workout,
        now: Instant,
    ): Workout {
        val entryId = checkNotNull(workout.entryOfSet(setId)).id
        val changed = workout.updateSets(setOf(setId)) { it.copy(status = SetStatus.Known.PENDING, completedAt = null) }
        return changed.pointingAt(pointer ?: CurrentPointer(entryId))
    }

    override fun revert(before: Workout): WorkoutEdit {
        val set = checkNotNull(before.set(setId))
        return CompleteSet(setId, set.values, set.completedAt, before.pointer)
    }
}

/** Typed values of a pending set, or a correction of a completed one. */
data class EditValues(
    val setId: String,
    val values: SetValues,
) : WorkoutEdit() {
    override fun applies(workout: Workout) = workout.editableSet(setId) != null && WorkoutRules.isValid(values)

    override fun change(
        workout: Workout,
        now: Instant,
    ) = workout.updateSets(setOf(setId)) { it.copy(values = values) }

    override fun revert(before: Workout) = EditValues(setId, checkNotNull(before.set(setId)).values)
}

/** Skips the pending ones of [setIds]. */
data class SkipSet(
    val setIds: Set<String>,
    val pointer: CurrentPointer? = null,
) : WorkoutEdit() {
    override fun applies(workout: Workout) = workout.state == WorkoutState.Known.ACTIVE && pending(workout).isNotEmpty()

    override fun change(
        workout: Workout,
        now: Instant,
    ): Workout {
        val skipped = pending(workout)
        val current = CurrentRules.currentExercise(workout)?.id
        val changed = workout.updateSets(skipped) { it.copy(status = SetStatus.Known.SKIPPED) }
        return pointer?.let(changed::pointingAt)
            ?: current
                ?.takeIf { id -> workout.exercise(id)?.sets?.any { it.id in skipped } == true }
                ?.let(changed::advancedFrom)
            ?: changed
    }

    override fun revert(before: Workout) = ReopenSet(pending(before), before.pointer)

    private fun pending(workout: Workout): Set<String> =
        setIds.filterTo(mutableSetOf()) { workout.skippableSet(it)?.status == SetStatus.Known.PENDING }
}

/** Makes skipped sets pending again, only while the workout is active. */
data class ReopenSet(
    val setIds: Set<String>,
    val pointer: CurrentPointer? = null,
) : WorkoutEdit() {
    override fun applies(workout: Workout) = workout.state == WorkoutState.Known.ACTIVE && skipped(workout).isNotEmpty()

    override fun change(
        workout: Workout,
        now: Instant,
    ): Workout {
        val reopened = skipped(workout)
        val changed = workout.updateSets(reopened) { it.copy(status = SetStatus.Known.PENDING) }
        return changed.pointingAt(pointer ?: CurrentPointer(workout.entryOfSet(reopened.first())?.id))
    }

    override fun revert(before: Workout) = SkipSet(skipped(before), before.pointer)

    private fun skipped(workout: Workout): Set<String> =
        setIds.filterTo(mutableSetOf()) { workout.skippableSet(it)?.status == SetStatus.Known.SKIPPED }
}

data class AddSet(
    val exerciseEntryId: String,
    val set: WorkoutSet,
    val pointer: CurrentPointer? = null,
) : WorkoutEdit() {
    override fun applies(workout: Workout): Boolean {
        val entry = workout.editableExercise(exerciseEntryId) ?: return false
        return WorkoutRules.canAddSet(entry) && workout.set(set.id) == null
    }

    override fun change(
        workout: Workout,
        now: Instant,
    ): Workout {
        val changed =
            workout.updateExercise(exerciseEntryId) { it.copy(sets = (it.sets + set).sortedWith(setDisplayOrder)) }
        return pointer?.let(changed::pointingAt) ?: changed
    }

    override fun revert(before: Workout) = RemoveSet(set.id, before.pointer)

    companion object {
        /**
         * A working set that shows what the last one does: what was logged on a completed one, else the same planned
         * and entered values.
         */
        fun following(
            exercise: WorkoutExercise,
            id: String,
        ): WorkoutSet {
            val last = exercise.sets.lastOrNull { it.kind != SetKind.Known.WARMUP }
            return WorkoutSet(
                id = id,
                position = (exercise.sets.maxOfOrNull { it.position } ?: -1) + 1,
                kind = SetKind.Known.WORKING,
                values = last?.values ?: SetValues(),
                targets = last?.takeUnless { it.status == SetStatus.Known.COMPLETED }?.targets ?: SetValues(),
                cooldownSeconds = (last ?: exercise.sets.lastOrNull())?.cooldownSeconds,
            )
        }
    }
}

data class RemoveSet(
    val setId: String,
    val pointer: CurrentPointer? = null,
) : WorkoutEdit() {
    override fun applies(workout: Workout) = workout.editableSet(setId) != null

    override fun change(
        workout: Workout,
        now: Instant,
    ): Workout {
        val entryId = checkNotNull(workout.entryOfSet(setId)).id
        val wasCurrent = workout.isCurrent(entryId)
        val changed =
            workout.updateExercise(
                entryId,
            ) { entry -> entry.copy(sets = entry.sets.filter { it.id != setId }) }
        return pointer?.let(changed::pointingAt) ?: if (wasCurrent) changed.advancedFrom(entryId) else changed
    }

    override fun revert(before: Workout) =
        AddSet(checkNotNull(before.entryOfSet(setId)).id, checkNotNull(before.set(setId)), before.pointer)
}
