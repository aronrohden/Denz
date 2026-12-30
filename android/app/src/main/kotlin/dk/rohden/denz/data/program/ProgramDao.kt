package dk.rohden.denz.data.program

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** A program with how much it holds. */
data class ProgramSummaryRow(
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "lifecycle")
    val lifecycle: String,
    @ColumnInfo(name = "phases")
    val phases: Int,
    @ColumnInfo(name = "days")
    val days: Int,
)

/** Only [PlanWriter] writes. */
@Dao
interface ProgramDao {
    @Query("SELECT * FROM program WHERE id = :id")
    suspend fun findByIdIncludingDeleted(id: String): ProgramEntity?

    /** The user's own programs, or with [catalogue] the default ones. */
    @Query(
        """
        SELECT program.id AS id, program.name AS name, program.lifecycle AS lifecycle,
            (SELECT COUNT(*) FROM program_phase AS phase
                WHERE phase.program_id = program.id AND phase.deleted_at IS NULL) AS phases,
            (SELECT COUNT(*) FROM program_day AS day
                INNER JOIN program_phase AS phase ON phase.id = day.phase_id AND phase.deleted_at IS NULL
                WHERE day.program_id = program.id AND day.deleted_at IS NULL) AS days
        FROM program
        WHERE program.deleted_at IS NULL AND (program.default_key IS NOT NULL) = :catalogue
        """,
    )
    fun observeSummaries(catalogue: Boolean = false): Flow<List<ProgramSummaryRow>>

    @Query(
        "SELECT * FROM program WHERE deleted_at IS NULL AND default_key IS NULL AND lifecycle = 'active' ORDER BY id",
    )
    suspend fun findLiveActive(): List<ProgramEntity>

    @Query("SELECT name FROM program WHERE deleted_at IS NULL AND default_key IS NULL")
    suspend fun findOwnLiveNames(): List<String>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(program: ProgramEntity)

    @Update
    suspend fun update(program: ProgramEntity)
}
