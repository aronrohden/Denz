package dk.rohden.denz.data.schedule

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class CurrentProgramRunRow(
    @ColumnInfo(name = "program_id")
    val programId: String,
    @ColumnInfo(name = "program_name")
    val programName: String,
    @ColumnInfo(name = "run_id")
    val runId: String,
    @ColumnInfo(name = "run_created_at")
    val runCreatedAt: Long,
    @ColumnInfo(name = "start_day")
    val startDay: Long,
)

@Dao
interface ProgramRunDao {
    @Query("SELECT * FROM program_run WHERE id = :id")
    suspend fun findByIdIncludingDeleted(id: String): ProgramRunEntity?

    @Query(
        """
        SELECT * FROM program_run WHERE program_id = :programId AND deleted_at IS NULL
        ORDER BY created_at DESC, id DESC
        """,
    )
    suspend fun findLiveForProgram(programId: String): List<ProgramRunEntity>

    @Query("SELECT * FROM program_run WHERE deleted_at IS NULL AND program_id IN (:programIds)")
    suspend fun findLiveForPrograms(programIds: List<String>): List<ProgramRunEntity>

    @Query(
        """
        SELECT program.id AS program_id, program.name AS program_name, run.id AS run_id,
            run.created_at AS run_created_at, run.start_day AS start_day
        FROM program
        INNER JOIN program_run AS run ON run.program_id = program.id AND run.deleted_at IS NULL
        WHERE program.deleted_at IS NULL AND program.default_key IS NULL AND program.lifecycle = 'active'
            AND run.id = (
                SELECT latest_run.id FROM program_run AS latest_run
                WHERE latest_run.program_id = program.id AND latest_run.deleted_at IS NULL
                ORDER BY latest_run.created_at DESC, latest_run.id DESC LIMIT 1
            )
        ORDER BY run.start_day, program.name, program.id
        """,
    )
    fun observeCurrentActive(): Flow<List<CurrentProgramRunRow>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(run: ProgramRunEntity)

    @Update
    suspend fun update(run: ProgramRunEntity)
}
