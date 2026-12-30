package dk.rohden.denz.data.schedule

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ScheduleDecisionDao {
    @Query("SELECT * FROM schedule_decision WHERE id = :id")
    suspend fun findByIdIncludingDeleted(id: String): ScheduleDecisionEntity?

    @Query("SELECT * FROM schedule_decision WHERE program_id = :programId AND deleted_at IS NULL")
    suspend fun findLiveForProgram(programId: String): List<ScheduleDecisionEntity>

    @Query("SELECT * FROM schedule_decision WHERE run_id = :runId AND deleted_at IS NULL ORDER BY created_at, id")
    fun observeForRun(runId: String): Flow<List<ScheduleDecisionEntity>>

    @Query("SELECT * FROM schedule_decision WHERE run_id = :runId ORDER BY created_at, id")
    fun observeForRunIncludingDeleted(runId: String): Flow<List<ScheduleDecisionEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(decision: ScheduleDecisionEntity)

    @Update
    suspend fun update(decision: ScheduleDecisionEntity)
}
