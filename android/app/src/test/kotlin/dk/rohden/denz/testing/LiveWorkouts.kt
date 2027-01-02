package dk.rohden.denz.testing

import dk.rohden.denz.data.masterdata.Exercise
import dk.rohden.denz.domain.exercise.ExerciseIcon
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.workout.ActiveWorkoutSnapshot
import dk.rohden.denz.domain.workout.ExerciseStatus
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SnapshotExercise
import dk.rohden.denz.domain.workout.SnapshotSet
import java.time.Instant

/** An exercise of a live workout with one pending set per kind, named "[exerciseId]-<index>". */
internal fun snapshotExercise(
    exerciseId: String,
    status: ExerciseStatus,
    vararg kinds: SetKind,
) = SnapshotExercise(
    entryId = "$exerciseId-entry",
    exerciseId = exerciseId,
    optionId = null,
    status = status,
    sets = kinds.mapIndexed { index, kind -> SnapshotSet("$exerciseId-$index", kind, SetStatus.Known.PENDING, null) },
)

/** "Push" with the press done and the row, which is current, at its second set of three. */
internal fun liveWorkout(
    current: SnapshotExercise =
        snapshotExercise(
            "row",
            ExerciseStatus.CURRENT,
            SetKind.Known.WORKING,
            SetKind.Known.WORKING,
            SetKind.Known.WORKING,
        ),
    currentSetId: String = "row-1",
) = ActiveWorkoutSnapshot(
    workoutId = "live",
    name = "Push",
    startedAt = Instant.EPOCH,
    currentExerciseId = current.entryId,
    currentSetId = currentSetId,
    exercises = listOf(snapshotExercise("press", ExerciseStatus.COMPLETED, SetKind.Known.WORKING), current),
)

internal fun homeExercise(
    id: String,
    name: String,
) = Exercise(
    id = id,
    movement = name,
    variations = emptyList(),
    alternateNames = emptyList(),
    icon = ExerciseIcon.REPS_WEIGHT,
    pickedIcon = null,
    trackingType = TrackingType.Known.REPS_WEIGHT,
    muscles = emptyList(),
    cooldownSeconds = 90,
    archived = false,
    options = emptyList(),
    name = ExerciseName("", name, name),
)
