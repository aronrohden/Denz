package dk.rohden.denz.domain.workout

import dk.rohden.denz.domain.exercise.BetterDirection
import dk.rohden.denz.domain.exercise.LoadRules
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.gym.WEIGHT_TOLERANCE_KG
import dk.rohden.denz.domain.gym.WeightProfile
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.program.isStoredReps
import dk.rohden.denz.domain.program.isStoredWeight

/** A heavier weight to try, or less assistance, after last time went as planned. */
data class Suggestion(
    val weightKg: Double,
    /** The hardest weight of last time, which this is one step from. */
    val fromKg: Double,
)

object IncreaseSuggestion {
    fun of(
        trackingType: TrackingType,
        convention: WeightConvention,
        lastWorkout: List<PerformedSet>,
        profile: WeightProfile?,
    ): Suggestion? {
        val known = (convention as? WeightConvention.Known)?.takeIf(LoadRules::weightEntered)
        val applies =
            trackingType == TrackingType.Known.REPS_WEIGHT &&
                lastWorkout.isNotEmpty() &&
                lastWorkout.all { it.wentAsPlanned() }
        return if (applies && known != null && profile != null) nextStep(known, lastWorkout, profile) else null
    }

    /** Null when a later set was easier than an earlier one, or there is no harder weight. */
    private fun nextStep(
        convention: WeightConvention.Known,
        lastWorkout: List<PerformedSet>,
        profile: WeightProfile,
    ): Suggestion? {
        // Turned so that harder is always higher.
        val sign = if (LoadRules.betterDirection(convention) == BetterDirection.LOWER) -1 else 1
        val efforts = lastWorkout.map { sign * checkNotNull(it.values.weightKg) }
        val hardest = sign * efforts.max()
        val next = if (sign > 0) profile.stepUp(hardest) else profile.stepDown(hardest)
        val held = efforts.zipWithNext().none { (earlier, later) -> later < earlier - WEIGHT_TOLERANCE_KG }
        return next?.takeIf { held && isStoredWeight(it) }?.let { Suggestion(it, hardest) }
    }

    /** Puts [suggestion] on the pending working sets; null when there are none. */
    fun apply(
        exercise: WorkoutExercise,
        suggestion: Suggestion,
    ): ApplySuggestion? =
        exercise.sets
            .filter { it.kind == SetKind.Known.WORKING && it.status == SetStatus.Known.PENDING }
            .associate { it.id to it.values.copy(weightKg = suggestion.weightKg) }
            .takeIf { it.isNotEmpty() }
            ?.let(::ApplySuggestion)

    private fun PerformedSet.wentAsPlanned(): Boolean {
        val reps = values.reps
        val target = targets.reps?.takeIf(::isStoredReps)
        return counts && values.weightKg != null && reps != null && (target == null || reps >= target)
    }
}
