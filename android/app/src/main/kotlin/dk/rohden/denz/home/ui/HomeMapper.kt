package dk.rohden.denz.home.ui

import androidx.compose.runtime.Immutable
import dk.rohden.denz.data.masterdata.Exercise
import dk.rohden.denz.data.masterdata.nameWith
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.timer.RestTimer
import dk.rohden.denz.domain.workout.ActiveWorkoutSnapshot
import dk.rohden.denz.domain.workout.ExerciseStatus
import dk.rohden.denz.domain.workout.SnapshotExercise
import java.time.Instant

@Immutable
data class ActiveExercise(
    /** Null when the exercise is gone. */
    val name: String?,
    /** The number of the current working set; null during a warm-up. */
    val setNumber: Int?,
    val workingSets: Int,
)

/** The live workout as its card on Home shows it. */
@Immutable
data class ActiveWorkoutModel(
    val workoutId: String,
    val name: String,
    val startedAt: Instant,
    val statuses: List<ExerciseStatus>,
    /** Null when nothing is pending. */
    val exercise: ActiveExercise?,
    /** Null while nobody rests. */
    val rest: RestTimer? = null,
)

internal object HomeMapper {
    fun currentEntry(snapshot: ActiveWorkoutSnapshot): SnapshotExercise? =
        snapshot.exercises.firstOrNull { it.entryId == snapshot.currentExerciseId }

    /** [known] holds the exercise of the current entry, unless it is gone. */
    fun activeWorkout(
        snapshot: ActiveWorkoutSnapshot,
        known: List<Exercise>,
    ): ActiveWorkoutModel =
        ActiveWorkoutModel(
            workoutId = snapshot.workoutId,
            name = snapshot.name,
            startedAt = snapshot.startedAt,
            statuses = snapshot.exercises.map { it.status },
            exercise =
                currentEntry(snapshot)?.let { entry ->
                    val working = entry.sets.filter { it.kind != SetKind.Known.WARMUP }
                    val index = working.indexOfFirst { it.id == snapshot.currentSetId }
                    ActiveExercise(
                        name = known.firstOrNull { it.id == entry.exerciseId }?.nameWith(entry.optionId)?.full,
                        setNumber = (index + 1).takeIf { it > 0 },
                        workingSets = working.size,
                    )
                },
        )
}
