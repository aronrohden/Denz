package dk.rohden.denz.data.masterdata

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface VariationDao {
    @Query("SELECT * FROM variation WHERE deleted_at IS NULL")
    fun observeLive(): Flow<List<VariationEntity>>

    @Query("SELECT * FROM variation WHERE deleted_at IS NULL")
    suspend fun findLive(): List<VariationEntity>

    @Query("SELECT * FROM variation WHERE id = :id")
    suspend fun findByIdIncludingDeleted(id: String): VariationEntity?

    @Query("SELECT id FROM variation WHERE id IN (:ids)")
    suspend fun findIdsIncludingDeleted(ids: List<String>): List<String>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(variations: List<VariationEntity>)

    @Update
    suspend fun update(variation: VariationEntity)
}
