package dk.rohden.denz.domain.workout

import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import java.time.Instant

val WORKOUT_START: Instant = Instant.parse("2027-01-05T09:00:00Z")

fun workoutSet(
    id: String,
    position: Int = 0,
    status: SetStatus = SetStatus.Known.PENDING,
    kind: SetKind = SetKind.Known.WORKING,
    values: SetValues = SetValues(),
) = WorkoutSet(
    id = id,
    position = position,
    kind = kind,
    status = status,
    values = values,
    targets = SetValues(reps = 8, weightKg = 60.0),
    completedAt = WORKOUT_START.takeIf { status == SetStatus.Known.COMPLETED },
)

fun workoutExercise(
    id: String,
    position: Int,
    vararg sets: WorkoutSet,
) = WorkoutExercise(
    id = id,
    position = position,
    exerciseId = "exercise-$id",
    optionId = "option-$id",
    plannedOptionId = "option-$id",
    blockId = "block-$id",
    trackingType = TrackingType.Known.REPS_WEIGHT,
    convention = WeightConvention.Known.STACK,
    sets = sets.toList(),
)

fun activeWorkout(
    vararg exercises: WorkoutExercise,
    current: String? = exercises.firstOrNull()?.id,
) = Workout(
    id = "workout",
    occurrence = null,
    programId = null,
    name = "Quick workout",
    programName = null,
    phaseName = null,
    dayLabel = null,
    startedAt = WORKOUT_START,
    zoneId = "Europe/Copenhagen",
    state = WorkoutState.Known.ACTIVE,
    lastActivityAt = WORKOUT_START,
    ownerInstallId = "install",
    currentExerciseId = current,
    exercises = exercises.toList(),
)
