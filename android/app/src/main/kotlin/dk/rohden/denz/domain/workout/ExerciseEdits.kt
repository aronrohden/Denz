package dk.rohden.denz.domain.workout

import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import java.time.Instant

data class SkipExercise(
    val exerciseEntryId: String,
) : WorkoutEdit() {
    override fun applies(workout: Workout) =
        workout.state == WorkoutState.Known.ACTIVE &&
            workout.exercise(exerciseEntryId)?.hasPending == true

    override fun change(
        workout: Workout,
        now: Instant,
    ) = SkipSet(pendingSetIds(workout)).change(workout, now)

    override fun revert(before: Workout) = ReopenSet(pendingSetIds(before), before.pointer)

    private fun pendingSetIds(workout: Workout): Set<String> =
        checkNotNull(workout.exercise(exerciseEntryId))
            .sets
            .filter { it.status == SetStatus.Known.PENDING && !it.readOnly }
            .mapTo(mutableSetOf()) { it.id }
}

/** Swaps places with the current exercise and makes this one current. */
data class DoNow(
    val exerciseEntryId: String,
) : WorkoutEdit() {
    override fun applies(workout: Workout) =
        workout.state == WorkoutState.Known.ACTIVE &&
            workout.editableExercise(exerciseEntryId)?.hasPending == true &&
            !workout.isCurrent(exerciseEntryId)

    override fun change(
        workout: Workout,
        now: Instant,
    ): Workout {
        val chosen = checkNotNull(workout.exercise(exerciseEntryId))
        val current = CurrentRules.currentExercise(workout)
        val positions =
            if (current == null) {
                emptyMap()
            } else {
                mapOf(chosen.id to current.position, current.id to chosen.position)
            }
        return workout.moved(positions).copy(currentExerciseId = exerciseEntryId)
    }

    override fun revert(before: Workout) = Reorder(before.exercises.associate { it.id to it.position }, before.pointer)
}

data class Jump(
    val exerciseEntryId: String?,
) : WorkoutEdit() {
    /** A pointer to an exercise that is gone is harmless, and an undo may have to restore one. */
    override fun applies(workout: Workout) = true

    override fun change(
        workout: Workout,
        now: Instant,
    ) = workout.copy(currentExerciseId = exerciseEntryId)

    override fun revert(before: Workout) = Jump(before.currentExerciseId)
}

data class Reorder(
    val positions: Map<String, Int>,
    val pointer: CurrentPointer? = null,
) : WorkoutEdit() {
    override fun applies(workout: Workout) = positions.keys.any { workout.exercise(it) != null }

    override fun change(
        workout: Workout,
        now: Instant,
    ): Workout {
        val moved = workout.moved(positions)
        return pointer?.let(moved::pointingAt) ?: moved
    }

    override fun revert(before: Workout) =
        Reorder(
            before.exercises.filter { it.id in positions }.associate { it.id to it.position },
            before.pointer,
        )

    companion object {
        fun of(exerciseEntryIds: List<String>) =
            Reorder(exerciseEntryIds.withIndex().associate { it.value to it.index })
    }
}

/** Other equipment, allowed until a set of the exercise is completed. */
data class SwitchOption(
    val exerciseEntryId: String,
    val optionId: String?,
    val convention: WeightConvention,
    /** By set id, what an undo puts back. The switch itself drops what was entered for the other equipment. */
    val restored: Map<String, SetValues> = emptyMap(),
) : WorkoutEdit() {
    override fun applies(workout: Workout) = workout.editableExercise(exerciseEntryId)?.hasCompleted == false

    override fun change(
        workout: Workout,
        now: Instant,
    ) = workout.updateExercise(exerciseEntryId) { entry ->
        entry.copy(
            optionId = optionId,
            convention = convention,
            sets = entry.sets.map { if (it.readOnly) it else it.copy(values = restored[it.id] ?: SetValues()) },
        )
    }

    override fun revert(before: Workout): WorkoutEdit {
        val entry = checkNotNull(before.exercise(exerciseEntryId))
        return SwitchOption(
            exerciseEntryId,
            entry.optionId,
            entry.convention,
            entry.sets.associate { it.id to it.values },
        )
    }
}

/** Puts [exercise] in the place of the entry with its id, while that one has no completed set. */
data class ReplaceExercise(
    val exercise: WorkoutExercise,
) : WorkoutEdit() {
    override fun applies(workout: Workout) = workout.editableExercise(exercise.id)?.hasCompleted == false

    override fun change(
        workout: Workout,
        now: Instant,
    ) = workout.updateExercise(exercise.id) { exercise.copy(position = it.position) }

    override fun revert(before: Workout) = ReplaceExercise(checkNotNull(before.exercise(exercise.id)))

    companion object {
        /** The same number and kinds of sets for another exercise, without targets or typed values. */
        fun replacement(
            entry: WorkoutExercise,
            exerciseId: String,
            optionId: String?,
            trackingType: TrackingType,
            convention: WeightConvention,
            cooldownSeconds: Double,
        ): WorkoutExercise =
            entry.copy(
                exerciseId = exerciseId,
                optionId = optionId,
                plannedOptionId = null,
                blockId = null,
                trackingType = trackingType,
                convention = convention,
                planNote = null,
                sets =
                    entry.sets.map {
                        it.copy(values = SetValues(), targets = SetValues(), cooldownSeconds = cooldownSeconds)
                    },
            )
    }
}

data class AddExercise(
    val exercise: WorkoutExercise,
) : WorkoutEdit() {
    override fun applies(workout: Workout) =
        WorkoutRules.canAddExercise(workout) &&
            exercise.sets.size <= WorkoutRules.MAX_SETS &&
            workout.exercise(exercise.id) == null

    override fun change(
        workout: Workout,
        now: Instant,
    ) = workout.copy(exercises = (workout.exercises + exercise).sortedWith(exerciseDisplayOrder))

    override fun revert(before: Workout) = RemoveExercise(exercise.id, before.pointer)

    companion object {
        private const val NEW_SETS = 3

        /** An exercise added at the end, with empty working sets. */
        fun added(
            workout: Workout,
            exerciseId: String,
            optionId: String,
            trackingType: TrackingType,
            convention: WeightConvention,
            cooldownSeconds: Double,
            newId: () -> String,
        ) = WorkoutExercise(
            id = newId(),
            position = (workout.exercises.maxOfOrNull { it.position } ?: -1) + 1,
            exerciseId = exerciseId,
            optionId = optionId,
            plannedOptionId = null,
            blockId = null,
            trackingType = trackingType,
            convention = convention,
            sets =
                List(NEW_SETS) {
                    WorkoutSet(newId(), it, SetKind.Known.WORKING, cooldownSeconds = cooldownSeconds)
                },
        )
    }
}

/** Takes back an added exercise. */
data class RemoveExercise(
    val exerciseEntryId: String,
    val pointer: CurrentPointer? = null,
) : WorkoutEdit() {
    override fun applies(workout: Workout) = workout.exercise(exerciseEntryId) != null

    override fun change(
        workout: Workout,
        now: Instant,
    ): Workout {
        val changed = workout.copy(exercises = workout.exercises.filter { it.id != exerciseEntryId })
        return pointer?.let(changed::pointingAt) ?: changed
    }

    override fun revert(before: Workout) = AddExercise(checkNotNull(before.exercise(exerciseEntryId)))
}

/** Sets the suggested values on the pending sets named. */
data class ApplySuggestion(
    val values: Map<String, SetValues>,
) : WorkoutEdit() {
    override fun applies(workout: Workout) =
        values.isNotEmpty() &&
            values.all { (setId, value) -> workout.editableSet(setId) != null && WorkoutRules.isValid(value) }

    override fun change(
        workout: Workout,
        now: Instant,
    ) = workout.updateSets(values.keys) { it.copy(values = values.getValue(it.id)) }

    override fun revert(before: Workout) =
        ApplySuggestion(values.keys.associateWith { checkNotNull(before.set(it)).values })
}

private fun Workout.moved(positions: Map<String, Int>): Workout =
    copy(
        exercises =
            exercises
                .map { entry -> positions[entry.id]?.let { entry.copy(position = it) } ?: entry }
                .sortedWith(exerciseDisplayOrder),
    )
