package dk.rohden.denz.workout.ui

import dk.rohden.denz.domain.workout.CurrentPointer
import dk.rohden.denz.domain.workout.CurrentRules
import dk.rohden.denz.domain.workout.Jump
import dk.rohden.denz.domain.workout.Reorder
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutEdit

/** Moves around a running workout and orders its exercises, never the plan's. */
class ExerciseOrder internal constructor(
    private val apply: (WorkoutEdit) -> Unit,
    private val values: ValueEditor,
    private val active: () -> Workout?,
) {
    /** Makes the exercise current without changing the order. */
    fun jump(exerciseEntryId: String) {
        values.flush()
        if (active() != null) apply(Jump(exerciseEntryId))
    }

    /** A new order of the exercises, which leaves the current one current. */
    fun reorder(exerciseEntryIds: List<String>) {
        values.flush()
        val current = active() ?: return
        val pointer = CurrentPointer(CurrentRules.currentExercise(current)?.id)
        apply(Reorder.of(exerciseEntryIds).copy(pointer = pointer))
    }
}
