package dk.rohden.denz.data.workout

import androidx.room.Dao
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** What finishing abandoned workouts reads, and what it leaves to review. */
@Dao
interface AbandonedWorkoutDao {
    /** When the first other workout after [after] started. */
    @Query("SELECT MIN(started_at) FROM workout_log WHERE started_at > :after AND id != :id AND deleted_at IS NULL")
    fun observeFirstStartAfter(
        id: String,
        after: Long,
    ): Flow<Long?>

    @Query(
        """
        SELECT * FROM workout_log
        WHERE review_pending = 1 AND review_count > 0 AND state != 'active' AND deleted_at IS NULL
        ORDER BY started_at DESC, id
        """,
    )
    fun observePendingReviews(): Flow<List<WorkoutLogEntity>>
}
