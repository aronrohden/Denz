package dk.rohden.denz.data.masterdata

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface EquipmentDao {
    @Query("SELECT * FROM equipment WHERE deleted_at IS NULL")
    fun observeLive(): Flow<List<EquipmentEntity>>

    @Query("SELECT * FROM equipment WHERE deleted_at IS NULL")
    suspend fun findLive(): List<EquipmentEntity>

    @Query("SELECT * FROM equipment WHERE id = :id")
    suspend fun findByIdIncludingDeleted(id: String): EquipmentEntity?

    @Query("SELECT id FROM equipment WHERE id IN (:ids)")
    suspend fun findIdsIncludingDeleted(ids: List<String>): List<String>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(equipment: List<EquipmentEntity>)

    @Update
    suspend fun update(equipment: EquipmentEntity)
}
