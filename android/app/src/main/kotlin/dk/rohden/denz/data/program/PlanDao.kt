package dk.rohden.denz.data.program

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * The rows below a program, read a whole program at a time. Only [PlanWriter] writes. One DAO holds them all, so that
 * the rule on who writes them covers every one, which makes it larger than Detekt would have it.
 */
@Suppress("TooManyFunctions")
@Dao
interface PlanDao {
    @Query("SELECT * FROM program_phase WHERE program_id = :programId AND deleted_at IS NULL")
    fun observePhases(programId: String): Flow<List<ProgramPhaseEntity>>

    @Query("SELECT * FROM program_day WHERE program_id = :programId AND deleted_at IS NULL")
    fun observeDays(programId: String): Flow<List<ProgramDayEntity>>

    @Query("SELECT * FROM program_session WHERE program_id = :programId AND deleted_at IS NULL")
    fun observeSessions(programId: String): Flow<List<ProgramSessionEntity>>

    @Query("SELECT * FROM program_block WHERE program_id = :programId AND deleted_at IS NULL")
    fun observeBlocks(programId: String): Flow<List<ProgramBlockEntity>>

    @Query("SELECT * FROM program_set WHERE program_id = :programId AND deleted_at IS NULL")
    fun observeSets(programId: String): Flow<List<ProgramSetEntity>>

    @Query(
        """
        SELECT EXISTS(
            SELECT 1 FROM program_block AS block
            INNER JOIN program ON program.id = block.program_id AND program.deleted_at IS NULL
            WHERE block.exercise_id = :exerciseId AND block.deleted_at IS NULL
        )
        """,
    )
    fun observeExercisePlanned(exerciseId: String): Flow<Boolean>

    /** The program of a phase, day, session or block, deleted ones included. */
    @Query(
        """
        SELECT program_id FROM program_phase WHERE id = :id
        UNION SELECT program_id FROM program_day WHERE id = :id
        UNION SELECT program_id FROM program_session WHERE id = :id
        UNION SELECT program_id FROM program_block WHERE id = :id
        """,
    )
    suspend fun findProgramIdIncludingDeleted(id: String): String?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPhases(phases: List<ProgramPhaseEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertDays(days: List<ProgramDayEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSessions(sessions: List<ProgramSessionEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertBlocks(blocks: List<ProgramBlockEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSets(sets: List<ProgramSetEntity>)

    @Query("SELECT * FROM program_phase WHERE program_id = :programId")
    suspend fun findPhasesIncludingDeleted(programId: String): List<ProgramPhaseEntity>

    @Query("SELECT * FROM program_day WHERE program_id = :programId")
    suspend fun findDaysIncludingDeleted(programId: String): List<ProgramDayEntity>

    @Query("SELECT * FROM program_session WHERE program_id = :programId")
    suspend fun findSessionsIncludingDeleted(programId: String): List<ProgramSessionEntity>

    @Query("SELECT * FROM program_block WHERE program_id = :programId")
    suspend fun findBlocksIncludingDeleted(programId: String): List<ProgramBlockEntity>

    @Query("SELECT * FROM program_set WHERE program_id = :programId")
    suspend fun findSetsIncludingDeleted(programId: String): List<ProgramSetEntity>

    @Update
    suspend fun update(
        phases: List<ProgramPhaseEntity>,
        days: List<ProgramDayEntity>,
        sessions: List<ProgramSessionEntity>,
        blocks: List<ProgramBlockEntity>,
        sets: List<ProgramSetEntity>,
    )
}
