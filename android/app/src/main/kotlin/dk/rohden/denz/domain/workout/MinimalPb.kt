package dk.rohden.denz.domain.workout

import dk.rohden.denz.domain.exercise.BetterDirection
import dk.rohden.denz.domain.exercise.LoadRules
import dk.rohden.denz.domain.exercise.PbThreshold
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention

/** The best completed set, until the record engine of `records-summary` takes over. */
object MinimalPb {
    /** [completed] holds only sets that count. Null when none of them reaches the [threshold]. */
    fun of(
        trackingType: TrackingType,
        convention: WeightConvention,
        threshold: PbThreshold?,
        completed: Collection<SetValues>,
    ): SetValues? {
        val minReps = (threshold as? PbThreshold.MinReps)?.reps ?: 0
        val minDistance = (threshold as? PbThreshold.MinDistance)?.metres ?: 0.0
        return when (trackingType) {
            TrackingType.Known.REPS_WEIGHT -> {
                repsWeight(convention, minReps, completed)
            }

            TrackingType.Known.REPS -> {
                completed.filter { it.reps != null }.maxByOrNull { checkNotNull(it.reps) }
            }

            TrackingType.Known.DURATION -> {
                completed.filter { it.durationSeconds != null }.maxByOrNull { checkNotNull(it.durationSeconds) }
            }

            TrackingType.Known.DISTANCE, TrackingType.Known.DISTANCE_DURATION -> {
                completed
                    .filter { it.distanceM != null }
                    .maxWithOrNull(
                        compareBy<SetValues> { it.distanceM }.thenByDescending { it.durationSeconds ?: 0.0 },
                    )
            }

            TrackingType.Known.WEIGHT_DISTANCE -> {
                completed
                    .filter { it.weightKg != null && it.distanceM != null && it.distanceM >= minDistance }
                    .maxWithOrNull(compareBy<SetValues> { it.weightKg }.thenBy { it.distanceM })
            }

            is TrackingType.Unknown -> {
                null
            }
        }
    }

    private fun repsWeight(
        convention: WeightConvention,
        minReps: Int,
        completed: Collection<SetValues>,
    ): SetValues? {
        val known = convention as? WeightConvention.Known
        if (known != null && !LoadRules.weightEntered(known)) {
            return completed.filter { it.reps != null }.maxByOrNull { checkNotNull(it.reps) }
        }
        val qualifying = completed.filter { it.weightKg != null && it.reps != null && it.reps >= minReps }
        val lowerIsBetter = known?.let(LoadRules::betterDirection) == BetterDirection.LOWER
        val sign = if (lowerIsBetter) -1 else 1
        return qualifying.maxWithOrNull(
            compareBy<SetValues> { sign * checkNotNull(it.weightKg) }.thenBy { it.reps },
        )
    }
}
