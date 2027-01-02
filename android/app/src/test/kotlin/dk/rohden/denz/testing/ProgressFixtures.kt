package dk.rohden.denz.testing

import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.progress.ProgressSetReader
import dk.rohden.denz.data.progress.ProgressSetRow
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.data.workout.WorkoutWriter
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutEdit
import dk.rohden.denz.domain.workout.WorkoutState
import dk.rohden.denz.domain.workout.activeWorkout
import dk.rohden.denz.domain.workout.workoutExercise
import dk.rohden.denz.domain.workout.workoutSet
import java.time.Clock
import java.time.Instant
import java.util.Collections

/** One exercise of a logged workout: completed sets of [values]. */
internal data class LoggedExercise(
    val exerciseId: String,
    val values: List<SetValues>,
    val convention: WeightConvention = WeightConvention.Known.TOTAL_INCL_BAR,
    val trackingType: TrackingType = TrackingType.Known.REPS_WEIGHT,
    val optionId: String? = null,
)

internal fun loggedWorkout(
    id: String,
    startedAt: Instant,
    vararg exercises: LoggedExercise,
    state: WorkoutState = WorkoutState.Known.COMPLETED,
    status: SetStatus = SetStatus.Known.COMPLETED,
    zoneId: String = "Europe/Copenhagen",
): Workout {
    val entries =
        exercises.mapIndexed { index, logged ->
            val sets =
                logged.values.mapIndexed { number, values ->
                    workoutSet("$id-$index-$number", number, status, values = values)
                }
            workoutExercise("$id-$index", index, *sets.toTypedArray()).copy(
                exerciseId = logged.exerciseId,
                optionId = logged.optionId,
                plannedOptionId = logged.optionId,
                trackingType = logged.trackingType,
                convention = logged.convention,
            )
        }
    return activeWorkout(*entries.toTypedArray()).copy(
        id = id,
        state = state,
        startedAt = startedAt,
        lastActivityAt = startedAt,
        zoneId = zoneId,
    )
}

/** Writes workouts the way the app does. */
internal class WorkoutLog(
    database: DenzDatabase,
    queue: LocalUserWriteQueue,
    private val clock: Clock,
) {
    private val writer = WorkoutWriter(database, queue, clock)

    suspend fun store(workout: Workout) = check(writer.insert(workout, writer.nextSequence()).await())

    suspend fun edit(
        workoutId: String,
        edit: WorkoutEdit,
    ) = check(writer.write(workoutId, edit, clock.instant(), writer.nextSequence()).await())
}

/** Tells which workouts were read. */
internal class RecordingSetReader(
    private val reader: ProgressSetReader,
) : ProgressSetReader by reader {
    val read: MutableList<List<String>> = Collections.synchronizedList(mutableListOf())
    val rows: MutableList<ProgressSetRow> = Collections.synchronizedList(mutableListOf())

    override suspend fun readSets(workoutIds: List<String>): List<ProgressSetRow> {
        read += workoutIds
        return reader.readSets(workoutIds).also { rows += it }
    }
}
