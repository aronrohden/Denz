package dk.rohden.denz.domain.records

import dk.rohden.denz.domain.exercise.DEFAULT_PB_MIN_REPS
import dk.rohden.denz.domain.exercise.PbThreshold
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.exercise.effectivePbThreshold
import dk.rohden.denz.domain.workout.WORKOUT_START
import java.time.Duration

internal val PRESS = RecordKey("press", "barbell")

internal fun setup(
    minReps: Int = 1,
    convention: WeightConvention = WeightConvention.Known.TOTAL_INCL_BAR,
) = RecordSetup(TrackingType.Known.REPS_WEIGHT, convention, PbThreshold.MinReps(minReps, followsDefault = true))

/** The set [position] of the workout [day] days after the first one, which is called after its day. */
internal fun recordSet(
    day: Int,
    reps: Int,
    weightKg: Double?,
    position: Int = 0,
    convention: WeightConvention = WeightConvention.Known.TOTAL_INCL_BAR,
): RecordSet {
    val startedAt = WORKOUT_START.plus(Duration.ofDays(day.toLong()))
    return RecordSet(
        setId = "$day-$position",
        workoutId = "workout-$day",
        startedAt = startedAt,
        completedAt = startedAt.plusSeconds(position.toLong()),
        entryPosition = 0,
        setPosition = position,
        trackingType = TrackingType.Known.REPS_WEIGHT,
        convention = convention,
        reps = reps,
        weightKg = weightKg,
    )
}

internal fun timeline(
    vararg sets: RecordSet,
    setup: RecordSetup = setup(),
) = RecordTimeline.fold(PRESS, sets.toList(), setup)

/** A set of the workout [day] of an exercise that is tracked some other way than by reps and weight. */
internal fun trackedSet(
    day: Int,
    trackingType: TrackingType,
    reps: Int? = null,
    weightKg: Double? = null,
    seconds: Double? = null,
    metres: Double? = null,
    convention: WeightConvention = WeightConvention.Known.TOTAL_INCL_BAR,
) = recordSet(day, 0, weightKg, convention = convention)
    .copy(trackingType = trackingType, reps = reps, durationSeconds = seconds, distanceM = metres)

internal fun trackedRecords(
    trackingType: TrackingType,
    vararg sets: RecordSet,
    minDistanceM: Double? = null,
    convention: WeightConvention = WeightConvention.Known.TOTAL_INCL_BAR,
): CurrentRecords {
    val threshold = effectivePbThreshold(trackingType, null, minDistanceM, DEFAULT_PB_MIN_REPS)
    return RecordTimeline.fold(PRESS, sets.toList(), RecordSetup(trackingType, convention, threshold)).current()
}

internal fun heaviest(
    weightKg: Double,
    reps: Int,
) = RecordValue(weightKg, reps)
