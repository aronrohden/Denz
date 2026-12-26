package dk.rohden.denz.data.masterdata

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ExerciseEquipmentOptionDao {
    /** Options of a deleted or missing equipment type are left out. */
    @Query(
        """
        SELECT o.*, e.name AS equipment_name, e.show_in_name AS equipment_show_in_name,
            e.archived AS equipment_archived
        FROM exercise_equipment_option o
        JOIN equipment e ON e.id = o.equipment_id AND e.deleted_at IS NULL
        WHERE o.deleted_at IS NULL
        """,
    )
    fun observeLive(): Flow<List<OptionWithEquipment>>

    @Query("SELECT * FROM exercise_equipment_option WHERE deleted_at IS NULL")
    suspend fun findLive(): List<ExerciseEquipmentOptionEntity>

    @Query("SELECT * FROM exercise_equipment_option WHERE id = :id")
    suspend fun findByIdIncludingDeleted(id: String): ExerciseEquipmentOptionEntity?

    @Query("SELECT id FROM exercise_equipment_option WHERE id IN (:ids)")
    suspend fun findIdsIncludingDeleted(ids: List<String>): List<String>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(options: List<ExerciseEquipmentOptionEntity>)

    @Update
    suspend fun update(option: ExerciseEquipmentOptionEntity)
}
