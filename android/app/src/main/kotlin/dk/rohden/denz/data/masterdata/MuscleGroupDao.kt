package dk.rohden.denz.data.masterdata

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface MuscleGroupDao {
    @Query("SELECT * FROM muscle_group WHERE deleted_at IS NULL")
    fun observeLive(): Flow<List<MuscleGroupEntity>>

    @Query("SELECT * FROM muscle_group WHERE deleted_at IS NULL")
    suspend fun findLive(): List<MuscleGroupEntity>

    @Query("SELECT * FROM muscle_group WHERE id = :id")
    suspend fun findByIdIncludingDeleted(id: String): MuscleGroupEntity?

    @Query("SELECT id FROM muscle_group WHERE id IN (:ids)")
    suspend fun findIdsIncludingDeleted(ids: List<String>): List<String>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(groups: List<MuscleGroupEntity>)

    @Update
    suspend fun update(group: MuscleGroupEntity)
}
