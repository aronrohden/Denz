package dk.rohden.denz.domain.workout

import dk.rohden.denz.domain.program.SetKind

/**
 * The values every set of an exercise shows, field by field from the first source that has one: what the user entered
 * on the set, what the user changed on the latest completed working set, the planned target, the last result for the
 * same position. Values out of range count as absent.
 */
object PrefillRules {
    fun prefill(
        exercise: WorkoutExercise,
        /** The completed working sets of the last result, in order. */
        history: List<SetValues> = emptyList(),
        firstTime: Boolean = false,
    ): Map<String, SetValues> {
        // A target belongs to the planned equipment only.
        val planned = exercise.optionId == exercise.plannedOptionId
        var carried = SetValues()
        var position = 0
        return exercise.sets.associate { set ->
            val warmup = set.kind == SetKind.Known.WARMUP
            val target = if (planned) set.targets.valid() else SetValues()
            val proposed =
                if (warmup) {
                    target
                } else {
                    val last =
                        history.takeUnless { firstTime }?.let { it.getOrNull(position) ?: it.lastOrNull() }
                    position++
                    carried.or(target).or(last?.valid() ?: SetValues())
                }
            val entered = set.values.valid()
            if (!warmup && set.status == SetStatus.Known.COMPLETED) carried = carried.changedBy(entered, proposed)
            set.id to entered.or(proposed)
        }
    }

    /** A value that differs from what was proposed was changed by the user, and stays carried until changed again. */
    private fun SetValues.changedBy(
        completed: SetValues,
        proposed: SetValues,
    ): SetValues =
        SetField.entries.fold(this) { carried, field ->
            val value = completed[field]
            if (value != null && value != proposed[field]) carried.with(field, value) else carried
        }

    private fun SetValues.or(other: SetValues): SetValues =
        SetField.entries.fold(this) { values, field -> values.with(field, values[field] ?: other[field]) }

    private fun SetValues.valid(): SetValues =
        SetField.entries.fold(this) { values, field ->
            val alone = SetValues().with(field, values[field])
            if (WorkoutRules.isValid(alone)) values else values.with(field, null)
        }
}
