package dk.rohden.denz.domain.workout

import dk.rohden.denz.domain.program.Block
import dk.rohden.denz.domain.program.Day
import dk.rohden.denz.domain.program.Lifecycle
import dk.rohden.denz.domain.program.MAX_BLOCKS_PER_SESSION
import dk.rohden.denz.domain.program.MAX_SETS_PER_BLOCK
import dk.rohden.denz.domain.program.Phase
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.PlanSet
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.Session

/** A performed workout as a plan: a draft program named after it, with one session of what was completed. */
object SessionFromWorkout {
    fun canPlan(workout: Workout): Boolean = planned(workout).isNotEmpty()

    /** Null when the workout has no completed set to plan. */
    fun program(
        workout: Workout,
        newId: () -> String,
    ): Program? {
        val blocks = planned(workout).take(MAX_BLOCKS_PER_SESSION).map { block(it, newId) }
        if (blocks.isEmpty()) return null
        val session = Session(newId(), name = null, timeOfDayMinutes = null, blocks = blocks)
        val day = Day(newId(), rest = false, sessions = listOf(session))
        val phase = Phase(newId(), name = null, length = PhaseLength.Once, gapDays = 0, days = listOf(day))
        return Program(
            id = newId(),
            name = workout.name,
            lifecycle = Lifecycle.Known.DRAFT,
            creditName = null,
            defaultKey = null,
            phases = listOf(phase),
        )
    }

    private fun planned(workout: Workout) =
        workout.exercises.filter { entry -> !entry.readOnly && entry.sets.any { it.isPlanned } }

    private val WorkoutSet.isPlanned: Boolean get() = !readOnly && status == SetStatus.Known.COMPLETED

    private fun block(
        entry: WorkoutExercise,
        newId: () -> String,
    ) = Block(
        id = newId(),
        exerciseId = entry.exerciseId,
        exercise = null,
        optionId = entry.optionId,
        effectiveOptionId = entry.optionId,
        notes = null,
        // What was done is kept as it is, whatever the exercise would propose.
        customised = true,
        sets =
            entry.sets
                .filter { it.isPlanned }
                .take(MAX_SETS_PER_BLOCK)
                .map { set(entry, it, newId) },
    )

    private fun set(
        entry: WorkoutExercise,
        set: WorkoutSet,
        newId: () -> String,
    ): PlanSet {
        val targets = WorkoutRules.validOnly(RequiredValues.recorded(entry, set.values))
        return PlanSet(
            id = newId(),
            kind = set.kind,
            reps = targets.reps,
            weightKg = targets.weightKg,
            durationSeconds = targets.durationSeconds,
            distanceM = targets.distanceM,
            // The cooldown follows the exercise.
            cooldownSeconds = null,
            effectiveCooldownSeconds = null,
        )
    }
}
