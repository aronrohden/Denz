package dk.rohden.denz.data.workout

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface WorkoutDao {
    @Transaction
    @Query("SELECT * FROM workout_log WHERE id = :id")
    suspend fun findIncludingDeleted(id: String): WorkoutRows?

    /** The workout this install is running, the latest one should there be more. */
    @Transaction
    @Query(
        """
        SELECT * FROM workout_log
        WHERE owner_install_id = :installId AND state = 'active' AND deleted_at IS NULL
        ORDER BY started_at DESC, id LIMIT 1
        """,
    )
    suspend fun findActive(installId: String): WorkoutRows?

    @Transaction
    @Query("SELECT * FROM workout_log WHERE run_id IN (:runIds) AND deleted_at IS NULL")
    fun observeForRuns(runIds: Set<String>): Flow<List<WorkoutRows>>

    @Transaction
    @Query("SELECT * FROM workout_log WHERE started_at BETWEEN :from AND :through AND deleted_at IS NULL")
    fun observeStartedBetween(
        from: Long,
        through: Long,
    ): Flow<List<WorkoutRows>>

    @Query("SELECT MAX(finished_at) FROM workout_log WHERE state != 'active' AND deleted_at IS NULL")
    fun observeLatestFinishedAt(): Flow<Long?>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(log: WorkoutLogEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertExercises(exercises: List<WorkoutExerciseEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSets(sets: List<WorkoutSetEntity>)

    @Update
    suspend fun update(log: WorkoutLogEntity)

    @Update
    suspend fun updateExercises(exercises: List<WorkoutExerciseEntity>)

    @Update
    suspend fun updateSets(sets: List<WorkoutSetEntity>)
}
