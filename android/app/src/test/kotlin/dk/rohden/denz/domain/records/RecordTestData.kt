package dk.rohden.denz.domain.records

import dk.rohden.denz.domain.exercise.PbThreshold
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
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

internal fun heaviest(
    weightKg: Double,
    reps: Int,
) = RecordValue(weightKg, reps)
