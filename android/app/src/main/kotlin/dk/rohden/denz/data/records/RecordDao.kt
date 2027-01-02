package dk.rohden.denz.data.records

import androidx.room.Dao
import androidx.room.Query
import dk.rohden.denz.domain.records.RecordKey
import kotlinx.coroutines.flow.Flow
import java.time.Instant

/** A completed working set of a finished workout with what places it. */
data class RecordRow(
    val exerciseId: String,
    val optionId: String?,
    val setId: String,
    val workoutId: String,
    val startedAt: Instant,
    val completedAt: Instant?,
    val entryPosition: Int,
    val setPosition: Int,
    val trackingType: String,
    val convention: String,
    val reps: Int?,
    val weightKg: Double?,
    val durationSeconds: Double?,
    val distanceM: Double?,
)

@Dao
interface RecordDao {
    /** What the exercises of the workout [workoutId] keep records by, in the order they are shown. */
    @Query(
        """
        SELECT exercise_id AS exerciseId, option_id AS optionId FROM workout_exercise
        WHERE workout_id = :workoutId AND deleted_at IS NULL
        ORDER BY position, id
        """,
    )
    fun observeKeys(workoutId: String): Flow<List<RecordKey>>

    /** The sets that can hold a record of any of [exerciseIds]. A workout in progress is not among them. */
    @Query(
        """
        SELECT e.exercise_id AS exerciseId, e.option_id AS optionId, s.id AS setId, l.id AS workoutId,
            l.started_at AS startedAt, s.completed_at AS completedAt, e.position AS entryPosition,
            s.position AS setPosition, e.tracking_type AS trackingType, e.convention AS convention,
            s.reps AS reps, s.weight_kg AS weightKg, s.duration_seconds AS durationSeconds, s.distance_m AS distanceM
        FROM workout_exercise e
        JOIN workout_set s ON s.exercise_entry_id = e.id AND s.deleted_at IS NULL AND s.kind = 'working'
            AND s.status = 'completed'
        JOIN workout_log l ON l.id = e.workout_id AND l.deleted_at IS NULL
            AND l.state IN ('completed', 'auto_finished')
        WHERE e.exercise_id IN (:exerciseIds) AND e.deleted_at IS NULL
        ORDER BY l.started_at, l.id, e.position, e.id, s.position, s.id
        """,
    )
    fun observeSets(exerciseIds: Set<String>): Flow<List<RecordRow>>
}
