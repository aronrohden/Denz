package dk.rohden.denz.domain.program

import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention

private const val DEFAULT_WORKING_SETS = 3

/** The one target that an edit writes. */
enum class TargetField {
    REPS,
    WEIGHT,
    DISTANCE,
    DURATION,
    COOLDOWN,
    ;

    fun get(set: PlanSet): Double? =
        when (this) {
            REPS -> set.reps?.toDouble()
            WEIGHT -> set.weightKg
            DISTANCE -> set.distanceM
            DURATION -> set.durationSeconds
            COOLDOWN -> set.cooldownSeconds
        }

    fun set(
        set: PlanSet,
        value: Double?,
    ): PlanSet =
        when (this) {
            REPS -> set.copy(reps = value?.toInt())
            WEIGHT -> set.copy(weightKg = value)
            DISTANCE -> set.copy(distanceM = value)
            DURATION -> set.copy(durationSeconds = value)
            COOLDOWN -> set.copy(cooldownSeconds = value)
        }

    /** Whether [value] may be planned. Planning nothing is always allowed. */
    fun accepts(value: Double?): Boolean =
        value == null ||
            when (this) {
                REPS -> value % 1 == 0.0 && isStoredReps(value.toInt())
                WEIGHT -> isStoredWeight(value)
                DISTANCE -> isStoredDistance(value)
                DURATION -> isStoredTime(value)
                COOLDOWN -> value % 1 == 0.0 && isValidCooldown(value.toInt())
            }
}

/** What the sets of the block can plan, which the exercise and the planned equipment decide. */
fun Block.targetFields(): List<TargetField> = targetFields(exercise, effectiveOptionId)

private fun targetFields(
    exercise: PlanExercise?,
    optionId: String?,
): List<TargetField> {
    val metrics = (exercise?.trackingType as? TrackingType.Known)?.metrics ?: return emptyList()
    val convention = exercise.options.firstOrNull { it.id == optionId }?.convention
    return listOfNotNull(
        TargetField.REPS.takeIf { metrics.reps },
        TargetField.WEIGHT.takeIf { metrics.weight && convention != WeightConvention.Known.BODYWEIGHT },
        TargetField.DISTANCE.takeIf { metrics.distance },
        TargetField.DURATION.takeIf { metrics.time },
    )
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
        val dropped = TargetField.entries - targetFields(exercise, optionId).toSet() - TargetField.COOLDOWN
        val sets = block.sets.map { set -> dropped.fold(set) { kept, field -> field.set(kept, null) } }
        return PlanEdit.SwapExercise(block.id, exercise.id, exercise, optionId, sets)
    }
}
