package dk.rohden.denz.domain.records

import dk.rohden.denz.domain.exercise.BetterDirection
import dk.rohden.denz.domain.exercise.DEFAULT_PB_MIN_REPS
import dk.rohden.denz.domain.exercise.LoadRules
import dk.rohden.denz.domain.exercise.PbThreshold
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.workout.WorkoutExercise

private val ESTIMATED_REPS = 1..12
private const val EPSILON = 1e-6

/** Which records a set can hold, and when one value beats another. */
object RecordRules {
    /** The first one is the main record. */
    fun typesFor(
        trackingType: TrackingType,
        convention: WeightConvention,
    ): List<RecordType> {
        // An exercise without equipment is read like a total weight.
        val known =
            if (convention.code == WorkoutExercise.NO_CODE) {
                WeightConvention.Known.TOTAL_INCL_BAR
            } else {
                convention as? WeightConvention.Known
            }
        return when {
            trackingType != TrackingType.Known.REPS_WEIGHT || known == null -> {
                emptyList()
            }

            !LoadRules.weightEntered(known) -> {
                listOf(RecordType.MOST_REPS)
            }

            LoadRules.betterDirection(known) == BetterDirection.LOWER -> {
                listOf(RecordType.LEAST_ASSISTANCE, RecordType.REPS_AT_WEIGHT)
            }

            known == WeightConvention.Known.WEIGHTED -> {
                listOf(RecordType.HEAVIEST, RecordType.REPS_AT_WEIGHT)
            }

            else -> {
                listOf(RecordType.HEAVIEST, RecordType.E1RM, RecordType.REPS_AT_WEIGHT)
            }
        }
    }

    /** What [set] counts with for each record type it qualifies for. */
    fun qualifying(
        set: RecordSet,
        threshold: PbThreshold?,
    ): Map<RecordType, RecordValue> {
        val reps = set.reps ?: return emptyMap()
        val minReps = (threshold as? PbThreshold.MinReps)?.reps ?: DEFAULT_PB_MIN_REPS
        return typesFor(set.trackingType, set.convention)
            .mapNotNull { type -> value(type, reps, set.weightKg, minReps)?.let { type to it } }
            .toMap()
    }

    /** Strictly better, so that a tie is never new. */
    fun isBetter(
        type: RecordType,
        value: RecordValue,
        than: RecordValue,
    ): Boolean = score(type, value) > score(type, than) + EPSILON

    private fun value(
        type: RecordType,
        reps: Int,
        weightKg: Double?,
        minReps: Int,
    ): RecordValue? =
        when (type) {
            RecordType.MOST_REPS -> {
                RecordValue(reps = reps)
            }

            RecordType.REPS_AT_WEIGHT -> {
                weightKg?.let { RecordValue(it, reps) }
            }

            RecordType.HEAVIEST, RecordType.LEAST_ASSISTANCE -> {
                weightKg?.takeIf { reps >= minReps }?.let { RecordValue(it, reps) }
            }

            RecordType.E1RM -> {
                weightKg
                    ?.takeIf { reps >= minReps && reps in ESTIMATED_REPS }
                    ?.let { RecordValue(it, reps, Epley.oneRepMax(it, reps)) }
            }
        }

    private fun score(
        type: RecordType,
        value: RecordValue,
    ): Double =
        when (type) {
            RecordType.HEAVIEST -> checkNotNull(value.weightKg)
            RecordType.LEAST_ASSISTANCE -> -checkNotNull(value.weightKg)
            RecordType.E1RM -> checkNotNull(value.estimatedKg)
            RecordType.REPS_AT_WEIGHT, RecordType.MOST_REPS -> checkNotNull(value.reps).toDouble()
        }
}
