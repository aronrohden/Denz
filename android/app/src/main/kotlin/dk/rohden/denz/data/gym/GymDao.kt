package dk.rohden.denz.data.gym

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface GymDao {
    @Query("SELECT * FROM gym WHERE deleted_at IS NULL")
    fun observeLive(): Flow<List<GymEntity>>

    @Query("SELECT id FROM gym WHERE id IN (:ids)")
    suspend fun findIdsIncludingDeleted(ids: List<String>): List<String>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(gyms: List<GymEntity>)
}
