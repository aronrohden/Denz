package dk.rohden.denz.data.gym

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** The equipment and plate rows of the gyms. */
@Dao
interface GymInventoryDao {
    @Query("SELECT * FROM gym_equipment WHERE available = 1 AND deleted_at IS NULL")
    fun observeAvailableEquipment(): Flow<List<GymEquipmentEntity>>

    @Query("SELECT * FROM gym_equipment WHERE gym_id = :gymId AND deleted_at IS NULL")
    fun observeLiveEquipment(gymId: String): Flow<List<GymEquipmentEntity>>

    @Query("SELECT * FROM gym_equipment WHERE gym_id = :gymId AND deleted_at IS NULL")
    suspend fun findLiveEquipment(gymId: String): List<GymEquipmentEntity>

    @Query("SELECT * FROM gym_equipment WHERE id IN (:ids)")
    suspend fun findEquipmentIncludingDeleted(ids: List<String>): List<GymEquipmentEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertEquipment(rows: List<GymEquipmentEntity>)

    @Update
    suspend fun updateEquipment(rows: List<GymEquipmentEntity>)

    @Query("SELECT * FROM gym_plate WHERE gym_id = :gymId AND deleted_at IS NULL")
    fun observeLivePlates(gymId: String): Flow<List<GymPlateEntity>>

    @Query("SELECT * FROM gym_plate WHERE gym_id = :gymId AND deleted_at IS NULL")
    suspend fun findLivePlates(gymId: String): List<GymPlateEntity>

    @Query("SELECT * FROM gym_plate WHERE id IN (:ids)")
    suspend fun findPlatesIncludingDeleted(ids: List<String>): List<GymPlateEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPlates(rows: List<GymPlateEntity>)

    @Update
    suspend fun updatePlates(rows: List<GymPlateEntity>)
}
