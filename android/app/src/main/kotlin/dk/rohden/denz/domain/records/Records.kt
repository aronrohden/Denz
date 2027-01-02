package dk.rohden.denz.domain.records

import dk.rohden.denz.domain.exercise.PbThreshold
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.workout.WorkoutExercise
import java.time.Instant

/** What records are kept by: an exercise with the equipment it was done with, which is null without equipment. */
data class RecordKey(
    val exerciseId: String,
    val optionId: String?,
)

val WorkoutExercise.recordKey: RecordKey get() = RecordKey(exerciseId, optionId)

/** A completed working set with values in range, and what places it among the others. */
data class RecordSet(
    val setId: String,
    val workoutId: String,
    val startedAt: Instant,
    val completedAt: Instant?,
    val entryPosition: Int,
    val setPosition: Int,
    val trackingType: TrackingType,
    val convention: WeightConvention,
    val reps: Int? = null,
    val weightKg: Double? = null,
    val durationSeconds: Double? = null,
    val distanceM: Double? = null,
)

/** How an exercise and option are set up now. Only sets logged the same way count. */
data class RecordSetup(
    val trackingType: TrackingType,
    val convention: WeightConvention,
    val threshold: PbThreshold?,
) {
    fun matches(set: RecordSet): Boolean = set.trackingType == trackingType && set.convention == convention
}

/** The order of the entries is the order in which records are named and listed. */
enum class RecordType {
    HEAVIEST,
    LEAST_ASSISTANCE,
    E1RM,
    REPS_AT_WEIGHT,
    MOST_REPS,
    LONGEST_DURATION,
    LONGEST_DISTANCE,
    FASTEST_PACE,
    HEAVIEST_AT_DISTANCE,
}

data class RecordValue(
    val weightKg: Double? = null,
    val reps: Int? = null,
    /** The estimated one-rep max, in the entry scale of the weight. */
    val estimatedKg: Double? = null,
    val durationSeconds: Double? = null,
    val distanceM: Double? = null,
)

/** [source] set a record; [previous] is the best before its workout, null where that workout is the baseline. */
data class RecordEvent(
    val type: RecordType,
    val value: RecordValue,
    val previous: RecordValue?,
    val source: RecordSet,
)
