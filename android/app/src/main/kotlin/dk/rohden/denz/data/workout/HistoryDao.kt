package dk.rohden.denz.data.workout

import androidx.room.Dao
import androidx.room.Query

@Dao
interface HistoryDao {
    /**
     * The working sets of the finished workouts with any of [exerciseIds], newest workout first and in the order shown.
     * Sets that were not completed are included, as they tell how a workout went.
     */
    @Query(
        """
        SELECT e.exercise_id AS exerciseId, e.option_id AS optionId, e.planned_option_id AS plannedOptionId,
            l.id AS workoutId, l.started_at AS startedAt, e.position AS entryPosition, s.id AS setId,
            s.position AS setPosition, s.completed_at AS completedAt, s.status AS status,
            s.reps AS reps, s.weight_kg AS weightKg, s.duration_seconds AS durationSeconds, s.distance_m AS distanceM,
            s.target_reps AS targetReps, s.target_weight_kg AS targetWeightKg,
            s.target_duration_seconds AS targetDurationSeconds, s.target_distance_m AS targetDistanceM,
            e.tracking_type AS trackingType, e.convention AS convention
        FROM workout_exercise e
        JOIN workout_set s ON s.exercise_entry_id = e.id AND s.deleted_at IS NULL AND s.kind = 'working'
        JOIN workout_log l ON l.id = e.workout_id AND l.deleted_at IS NULL
            AND l.state IN ('completed', 'auto_finished')
        WHERE e.exercise_id IN (:exerciseIds) AND e.deleted_at IS NULL AND l.id != :excludeWorkoutId
        ORDER BY l.started_at DESC, l.id, e.position, e.id, s.position, s.id
        """,
    )
    suspend fun findHistory(
        exerciseIds: Set<String>,
        excludeWorkoutId: String,
    ): List<HistoryRow>
}
