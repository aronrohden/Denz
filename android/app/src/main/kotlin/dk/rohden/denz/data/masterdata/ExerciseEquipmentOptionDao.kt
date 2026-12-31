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

    @Query(
        """
        SELECT o.*, e.name AS equipment_name, e.show_in_name AS equipment_show_in_name,
            e.archived AS equipment_archived
        FROM exercise_equipment_option o
        JOIN equipment e ON e.id = o.equipment_id AND e.deleted_at IS NULL
        WHERE o.exercise_id IN (:exerciseIds) AND o.deleted_at IS NULL
        """,
    )
    fun observeForExercises(exerciseIds: List<String>): Flow<List<OptionWithEquipment>>

    @Query("SELECT id FROM exercise_equipment_option WHERE exercise_id = :exerciseId AND deleted_at IS NULL")
    fun observeIds(exerciseId: String): Flow<List<String>>

    /** Exercises that are not deleted, each once however many options of the type it has. */
    @Query(
        """
        SELECT COUNT(DISTINCT e.id) FROM exercise e
        JOIN exercise_equipment_option o ON o.exercise_id = e.id AND o.deleted_at IS NULL
        WHERE e.deleted_at IS NULL AND o.equipment_id = :equipmentId
        """,
    )
    fun observeEquipmentUsage(equipmentId: String): Flow<Int>

    @Query(
        """
        SELECT COUNT(DISTINCT e.id) FROM exercise e
        JOIN exercise_equipment_option o ON o.exercise_id = e.id AND o.deleted_at IS NULL
        WHERE e.deleted_at IS NULL AND o.equipment_id = :equipmentId
        """,
    )
    suspend fun countEquipmentUsage(equipmentId: String): Int

    @Query(
        """
        SELECT DISTINCT o.equipment_id FROM exercise_equipment_option o
        JOIN exercise e ON e.id = o.exercise_id AND e.deleted_at IS NULL
        WHERE o.deleted_at IS NULL
        """,
    )
    fun observeUsedEquipmentIds(): Flow<List<String>>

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
