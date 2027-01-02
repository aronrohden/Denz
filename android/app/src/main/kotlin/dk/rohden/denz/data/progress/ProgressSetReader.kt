package dk.rohden.denz.data.progress

import androidx.room.Dao
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import java.time.Instant

/**
 * A finished workout and what tells that its rows changed. Every local write and every sync merge that changes a row
 * raises its revision, also when its update time stays.
 */
data class WorkoutFingerprint(
    val id: String,
    val startedAt: Instant,
    val zoneId: String,
    val revision: Long,
    val rowCount: Long,
)

/** A completed set of a finished workout. */
data class ProgressSetRow(
    val workoutId: String,
    val exerciseId: String,
    val optionId: String?,
    val trackingType: String,
    val convention: String,
    val kind: String,
    val reps: Int?,
    val weightKg: Double?,
    val durationSeconds: Double?,
    val distanceM: Double?,
)

/** A completed set of one exercise and option, warm-ups included, with what places it. */
data class TrendRow(
    val setId: String,
    val workoutId: String,
    val startedAt: Instant,
    val zoneId: String,
    val completedAt: Instant?,
    val entryPosition: Int,
    val setPosition: Int,
    val trackingType: String,
    val convention: String,
    val kind: String,
    val reps: Int?,
    val weightKg: Double?,
    val durationSeconds: Double?,
    val distanceM: Double?,
)

@Dao
interface ProgressSetReader {
    /** The finished workouts, newest first. Their tombstoned rows are counted too. */
    @Query(
        """
        SELECT l.id AS id, l.started_at AS startedAt, l.zone_id AS zoneId,
            l.local_revision + IFNULL(e.revision, 0) + IFNULL(s.revision, 0) AS revision,
            IFNULL(e.row_count, 0) + IFNULL(s.row_count, 0) AS rowCount
        FROM workout_log l
        LEFT JOIN (SELECT workout_id, SUM(local_revision) AS revision, COUNT(*) AS row_count
            FROM workout_exercise GROUP BY workout_id) e ON e.workout_id = l.id
        LEFT JOIN (SELECT workout_id, SUM(local_revision) AS revision, COUNT(*) AS row_count
            FROM workout_set GROUP BY workout_id) s ON s.workout_id = l.id
        WHERE l.deleted_at IS NULL AND l.state IN ('completed', 'auto_finished')
        ORDER BY l.started_at DESC, l.id
        """,
    )
    fun observeFingerprints(): Flow<List<WorkoutFingerprint>>

    @Query(
        """
        SELECT s.workout_id AS workoutId, e.exercise_id AS exerciseId, e.option_id AS optionId,
            e.tracking_type AS trackingType, e.convention AS convention, s.kind AS kind, s.reps AS reps,
            s.weight_kg AS weightKg, s.duration_seconds AS durationSeconds, s.distance_m AS distanceM
        FROM workout_set s
        JOIN workout_exercise e ON e.id = s.exercise_entry_id AND e.workout_id = s.workout_id
            AND e.deleted_at IS NULL
        WHERE s.workout_id IN (:workoutIds) AND s.deleted_at IS NULL AND s.status = 'completed'
        """,
    )
    suspend fun readSets(workoutIds: List<String>): List<ProgressSetRow>

    @Query(
        """
        SELECT s.id AS setId, l.id AS workoutId, l.started_at AS startedAt, l.zone_id AS zoneId,
            s.completed_at AS completedAt, e.position AS entryPosition, s.position AS setPosition,
            e.tracking_type AS trackingType, e.convention AS convention, s.kind AS kind, s.reps AS reps,
            s.weight_kg AS weightKg, s.duration_seconds AS durationSeconds, s.distance_m AS distanceM
        FROM workout_exercise e
        JOIN workout_set s ON s.exercise_entry_id = e.id AND s.deleted_at IS NULL AND s.status = 'completed'
        JOIN workout_log l ON l.id = e.workout_id AND l.deleted_at IS NULL
            AND l.state IN ('completed', 'auto_finished')
        WHERE e.exercise_id = :exerciseId AND e.option_id IS :optionId AND e.deleted_at IS NULL
        ORDER BY l.started_at, l.id, e.position, e.id, s.position, s.id
        """,
    )
    fun observeKeyRows(
        exerciseId: String,
        optionId: String?,
    ): Flow<List<TrendRow>>
}
