package dk.rohden.denz.testing

import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutSet
import dk.rohden.denz.domain.workout.WorkoutState
import dk.rohden.denz.testing.MasterDataFixture.Companion.NOW

/** An entry of [exerciseId] whose sets are named after it, such as "press-1". */
internal fun restEntry(
    exerciseId: String,
    vararg cooldowns: Double?,
    position: Int = 0,
    warmUpFirst: Boolean = false,
) = WorkoutExercise(
    id = "$exerciseId-entry",
    position = position,
    exerciseId = exerciseId,
    optionId = "$exerciseId-option",
    plannedOptionId = null,
    blockId = null,
    trackingType = TrackingType.Known.REPS_WEIGHT,
    convention = WeightConvention.Known.TOTAL_INCL_BAR,
    sets =
        cooldowns.mapIndexed { index, cooldown ->
            WorkoutSet(
                "$exerciseId-${index + 1}",
                index,
                if (warmUpFirst && index == 0) SetKind.Known.WARMUP else SetKind.Known.WORKING,
                values = SetValues(reps = 8, weightKg = 60.0),
                cooldownSeconds = cooldown,
            )
        },
)

/** An active workout with [exercises], owned by [owner]. */
internal fun restWorkout(
    owner: String,
    vararg exercises: WorkoutExercise,
    id: String = "resting",
) = Workout(
    id = id,
    occurrence = null,
    programId = null,
    name = "Push",
    programName = null,
    phaseName = null,
    dayLabel = null,
    startedAt = NOW,
    zoneId = "UTC",
    state = WorkoutState.Known.ACTIVE,
    lastActivityAt = NOW,
    ownerInstallId = owner,
    exercises = exercises.toList(),
)
