package dk.rohden.denz.domain.program

import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention

private const val DEFAULT_WORKING_SETS = 3

/** The one target that an edit writes. */
enum class TargetField {
    REPS,
    WEIGHT,
    ;

    fun get(set: PlanSet): Double? =
        when (this) {
            REPS -> set.reps?.toDouble()
            WEIGHT -> set.weightKg
        }

    fun set(
        set: PlanSet,
        value: Double?,
    ): PlanSet =
        when (this) {
            REPS -> set.copy(reps = value?.toInt())
            WEIGHT -> set.copy(weightKg = value)
        }
}

/** What a new block and a swapped one plan. */
object PlanBlocks {
    fun new(
        exercise: PlanExercise,
        optionId: String,
        newId: () -> String,
    ): Block =
        Block(
            id = newId(),
            exerciseId = exercise.id,
            exercise = exercise,
            optionId = optionId,
            effectiveOptionId = exercise.effectiveOptionId(optionId),
            notes = null,
            customised = false,
            sets =
                List(DEFAULT_WORKING_SETS) {
                    PlanSet(
                        id = newId(),
                        kind = SetKind.Known.WORKING,
                        reps = null,
                        weightKg = null,
                        durationSeconds = null,
                        distanceM = null,
                        cooldownSeconds = null,
                        effectiveCooldownSeconds = exercise.cooldownSeconds,
                    )
                },
        )

    /** The same sets, each with the targets that [exercise] records too. */
    fun swap(
        block: Block,
        exercise: PlanExercise,
        optionId: String,
    ): PlanEdit.SwapExercise {
        val metrics = (exercise.trackingType as? TrackingType.Known)?.metrics
        val convention = exercise.options.firstOrNull { it.id == optionId }?.convention
        val weighted = metrics?.weight == true && convention != WeightConvention.Known.BODYWEIGHT
        val sets =
            block.sets.map {
                it.copy(
                    reps = it.reps.takeIf { metrics?.reps == true },
                    weightKg = it.weightKg.takeIf { weighted },
                    durationSeconds = it.durationSeconds.takeIf { metrics?.time == true },
                    distanceM = it.distanceM.takeIf { metrics?.distance == true },
                )
            }
        return PlanEdit.SwapExercise(block.id, exercise.id, exercise, optionId, sets)
    }
}
