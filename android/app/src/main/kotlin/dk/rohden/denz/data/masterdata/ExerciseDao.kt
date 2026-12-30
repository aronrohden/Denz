package dk.rohden.denz.data.masterdata

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ExerciseDao {
    @Query("SELECT * FROM exercise WHERE deleted_at IS NULL")
    fun observeLive(): Flow<List<ExerciseEntity>>

    @Query("SELECT * FROM exercise WHERE deleted_at IS NULL")
    suspend fun findLive(): List<ExerciseEntity>

    @Query("SELECT * FROM exercise WHERE id IN (:ids) AND deleted_at IS NULL")
    fun observeByIds(ids: List<String>): Flow<List<ExerciseEntity>>

    @Query("SELECT * FROM exercise WHERE id = :id")
    suspend fun findByIdIncludingDeleted(id: String): ExerciseEntity?

    @Query("SELECT id FROM exercise WHERE id IN (:ids)")
    suspend fun findIdsIncludingDeleted(ids: List<String>): List<String>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(exercises: List<ExerciseEntity>)

    @Update
    suspend fun update(exercise: ExerciseEntity)
}
