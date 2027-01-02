package dk.rohden.denz.domain.records

import dk.rohden.denz.domain.exercise.BetterDirection
import dk.rohden.denz.domain.exercise.DEFAULT_PB_MIN_REPS
import dk.rohden.denz.domain.exercise.LoadRules
import dk.rohden.denz.domain.exercise.PbThreshold
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.workout.RequiredValues
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.get

private val ESTIMATED_REPS = 1..12
private const val EPSILON = 1e-6

/** Over less, a pace says nothing about how fast it was. */
private const val MIN_PACE_DISTANCE_M = 10.0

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
        if (known == null) return emptyList()
        return when (trackingType) {
            TrackingType.Known.REPS_WEIGHT -> repsWeightTypes(known)
            TrackingType.Known.REPS -> listOf(RecordType.MOST_REPS)
            TrackingType.Known.DURATION -> listOf(RecordType.LONGEST_DURATION)
            TrackingType.Known.DISTANCE -> listOf(RecordType.LONGEST_DISTANCE)
            TrackingType.Known.DISTANCE_DURATION -> listOf(RecordType.LONGEST_DISTANCE, RecordType.FASTEST_PACE)
            TrackingType.Known.WEIGHT_DISTANCE -> listOf(RecordType.HEAVIEST_AT_DISTANCE)
            is TrackingType.Unknown -> emptyList()
        }
    }

    private fun repsWeightTypes(convention: WeightConvention.Known): List<RecordType> =
        when {
            !LoadRules.weightEntered(convention) -> {
                listOf(RecordType.MOST_REPS)
            }

            LoadRules.betterDirection(convention) == BetterDirection.LOWER -> {
                listOf(RecordType.LEAST_ASSISTANCE, RecordType.REPS_AT_WEIGHT)
            }

            convention == WeightConvention.Known.WEIGHTED -> {
                listOf(RecordType.HEAVIEST, RecordType.REPS_AT_WEIGHT)
            }

            else -> {
                listOf(RecordType.HEAVIEST, RecordType.E1RM, RecordType.REPS_AT_WEIGHT)
            }
        }

    /** What [set] counts with for each record type it qualifies for. */
    fun qualifying(
        set: RecordSet,
        threshold: PbThreshold?,
    ): Map<RecordType, RecordValue> {
        val values = SetValues(set.reps, set.weightKg, set.durationSeconds, set.distanceM)
        // A set that misses a value of its tracking type does not count for any record.
        if (RequiredValues.fields(set.trackingType, set.convention).any { values[it] == null }) return emptyMap()
        return typesFor(set.trackingType, set.convention)
            .mapNotNull { type -> value(type, values, threshold)?.let { type to it } }
            .toMap()
    }

    /** Strictly better, so that a tie is never new. */
    fun isBetter(
        type: RecordType,
        value: RecordValue,
        than: RecordValue,
        convention: WeightConvention,
    ): Boolean = score(type, value, convention) > score(type, than, convention) + EPSILON

    private fun value(
        type: RecordType,
        values: SetValues,
        threshold: PbThreshold?,
    ): RecordValue? =
        when (type) {
            RecordType.HEAVIEST, RecordType.LEAST_ASSISTANCE, RecordType.E1RM,
            RecordType.REPS_AT_WEIGHT, RecordType.MOST_REPS,
            -> repsValue(type, values, threshold)

            RecordType.LONGEST_DURATION, RecordType.LONGEST_DISTANCE,
            RecordType.FASTEST_PACE, RecordType.HEAVIEST_AT_DISTANCE,
            -> timeOrDistanceValue(type, values, threshold)
        }

    private fun repsValue(
        type: RecordType,
        values: SetValues,
        threshold: PbThreshold?,
    ): RecordValue? {
        val reps = values.reps ?: return null
        val minReps = (threshold as? PbThreshold.MinReps)?.reps ?: DEFAULT_PB_MIN_REPS
        val weightKg = values.weightKg
        val heavy = weightKg?.takeIf { reps >= minReps }
        return when (type) {
            RecordType.MOST_REPS -> RecordValue(reps = reps)
            RecordType.REPS_AT_WEIGHT -> weightKg?.let { RecordValue(it, reps) }
            RecordType.E1RM -> heavy?.takeIf { reps in ESTIMATED_REPS }?.let { estimate(it, reps) }
            else -> heavy?.let { RecordValue(it, reps) }
        }
    }

    private fun estimate(
        weightKg: Double,
        reps: Int,
    ) = RecordValue(weightKg, reps, Epley.oneRepMax(weightKg, reps))

    private fun timeOrDistanceValue(
        type: RecordType,
        values: SetValues,
        threshold: PbThreshold?,
    ): RecordValue? {
        val durationSeconds = values.durationSeconds?.takeIf { it > 0 }
        val distanceM = values.distanceM?.takeIf { it > 0 }
        val minDistanceM = (threshold as? PbThreshold.MinDistance)?.metres ?: 0.0
        val farEnoughM = distanceM?.takeIf { it >= minDistanceM - EPSILON }
        return when (type) {
            RecordType.LONGEST_DURATION -> {
                durationSeconds?.let { RecordValue(durationSeconds = it) }
            }

            RecordType.LONGEST_DISTANCE -> {
                distanceM?.let { RecordValue(distanceM = it) }
            }

            RecordType.FASTEST_PACE -> {
                farEnoughM
                    ?.takeIf { it >= MIN_PACE_DISTANCE_M - EPSILON }
                    ?.let { far -> durationSeconds?.let { RecordValue(durationSeconds = it, distanceM = far) } }
            }

            else -> {
                farEnoughM?.let { far -> values.weightKg?.let { RecordValue(it, distanceM = far) } }
            }
        }
    }

    /** Higher is better. */
    private fun score(
        type: RecordType,
        value: RecordValue,
        convention: WeightConvention,
    ): Double =
        when (type) {
            RecordType.HEAVIEST -> {
                checkNotNull(value.weightKg)
            }

            RecordType.LEAST_ASSISTANCE -> {
                -checkNotNull(value.weightKg)
            }

            RecordType.E1RM -> {
                checkNotNull(value.estimatedKg)
            }

            RecordType.REPS_AT_WEIGHT, RecordType.MOST_REPS -> {
                checkNotNull(value.reps).toDouble()
            }

            RecordType.LONGEST_DURATION -> {
                checkNotNull(value.durationSeconds)
            }

            RecordType.LONGEST_DISTANCE -> {
                checkNotNull(value.distanceM)
            }

            RecordType.FASTEST_PACE -> {
                -Pace.secondsPerMetre(checkNotNull(value.durationSeconds), checkNotNull(value.distanceM))
            }

            RecordType.HEAVIEST_AT_DISTANCE -> {
                val weightKg = checkNotNull(value.weightKg)
                if (convention == WeightConvention.Known.ASSISTED) -weightKg else weightKg
            }
        }
}
