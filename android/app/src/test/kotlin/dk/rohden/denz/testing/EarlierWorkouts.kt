package dk.rohden.denz.testing

import dk.rohden.denz.data.workout.toEntity
import dk.rohden.denz.data.workout.toLogEntity
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutState
import dk.rohden.denz.domain.workout.activeWorkout
import kotlinx.coroutines.runBlocking
import java.time.Instant

/** Stores [entry] as the only exercise of a workout finished earlier. */
internal fun MasterDataFixture.storeFinishedWorkout(
    workoutId: String,
    startedAt: Instant,
    entry: WorkoutExercise,
) {
    val workout =
        activeWorkout(entry).copy(id = workoutId, state = WorkoutState.Known.COMPLETED, startedAt = startedAt)
    runBlocking {
        database.workoutDao().insert(workout.toLogEntity(startedAt))
        database.workoutDao().insertExercises(listOf(entry.toEntity(workoutId, startedAt)))
        database.workoutDao().insertSets(entry.sets.map { it.toEntity(workoutId, entry.id, startedAt) })
    }
}
