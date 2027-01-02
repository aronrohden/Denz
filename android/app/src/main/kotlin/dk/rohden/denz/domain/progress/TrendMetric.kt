package dk.rohden.denz.domain.progress

import dk.rohden.denz.domain.exercise.BetterDirection
import dk.rohden.denz.domain.exercise.LoadRules
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.records.RecordType
import dk.rohden.denz.domain.units.ValueKind
import dk.rohden.denz.domain.workout.WorkoutExercise

/** What a trend shows per workout: the best of its working sets, or a total of all its sets. */
enum class TrendMetric(
    val kind: ValueKind,
    /** The record that marks a point; null for totals, which have no records. */
    val recordType: RecordType?,
) {
    ESTIMATED_1RM(ValueKind.ESTIMATED_WEIGHT, RecordType.E1RM),
    TOP_SET(ValueKind.WEIGHT, RecordType.HEAVIEST),
    VOLUME(ValueKind.WEIGHT, null),
    LEAST_ASSISTANCE(ValueKind.WEIGHT, RecordType.LEAST_ASSISTANCE),
    MOST_REPS(ValueKind.REPS, RecordType.MOST_REPS),
    TOTAL_REPS(ValueKind.REPS, null),
    LONGEST_DURATION(ValueKind.DURATION, RecordType.LONGEST_DURATION),
    TOTAL_DURATION(ValueKind.DURATION, null),

    /** Called "Longest". */
    LONGEST_DISTANCE(ValueKind.DISTANCE, RecordType.LONGEST_DISTANCE),
    TOTAL_DISTANCE(ValueKind.DISTANCE, null),

    /** The same value as [LONGEST_DISTANCE] where a pace stands beside it, called "Longest distance". */
    LONGEST_TIMED_DISTANCE(ValueKind.DISTANCE, RecordType.LONGEST_DISTANCE),
    FASTEST_PACE(ValueKind.PACE, RecordType.FASTEST_PACE),

    /** Called "Heaviest": the load carried over a distance. */
    HEAVIEST_LOAD(ValueKind.WEIGHT, RecordType.HEAVIEST_AT_DISTANCE),
    ;

    val isTotal: Boolean get() = recordType == null

    val lowerIsBetter: Boolean get() = this == LEAST_ASSISTANCE || this == FASTEST_PACE

    companion object {
        /** The metrics of an exercise, the default one first; none for codes this version does not know. */
        fun forKey(
            trackingType: TrackingType,
            convention: WeightConvention,
        ): List<TrendMetric> {
            // An exercise without equipment is read like a total weight.
            val known =
                if (convention.code == WorkoutExercise.NO_CODE) {
                    WeightConvention.Known.TOTAL_INCL_BAR
                } else {
                    convention as? WeightConvention.Known
                }
            if (known == null) return emptyList()
            return when (trackingType) {
                TrackingType.Known.REPS_WEIGHT -> repsWeight(known)
                TrackingType.Known.REPS -> listOf(MOST_REPS, TOTAL_REPS)
                TrackingType.Known.DURATION -> listOf(LONGEST_DURATION, TOTAL_DURATION)
                TrackingType.Known.DISTANCE -> listOf(LONGEST_DISTANCE, TOTAL_DISTANCE)
                TrackingType.Known.DISTANCE_DURATION -> listOf(LONGEST_TIMED_DISTANCE, FASTEST_PACE)
                TrackingType.Known.WEIGHT_DISTANCE -> listOf(HEAVIEST_LOAD, TOTAL_DISTANCE)
                is TrackingType.Unknown -> emptyList()
            }
        }

        private fun repsWeight(convention: WeightConvention.Known): List<TrendMetric> =
            when {
                !LoadRules.weightEntered(convention) -> listOf(MOST_REPS, TOTAL_REPS)
                LoadRules.betterDirection(convention) == BetterDirection.LOWER -> listOf(LEAST_ASSISTANCE, TOTAL_REPS)
                convention == WeightConvention.Known.WEIGHTED -> listOf(TOP_SET, VOLUME)
                else -> listOf(ESTIMATED_1RM, TOP_SET, VOLUME)
            }
    }
}
