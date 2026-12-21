package dk.rohden.denz.data.user

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface UserPreferencesDao {
    @Query("SELECT * FROM user_preferences WHERE deleted_at IS NULL LIMIT 1")
    fun observeLive(): Flow<UserPreferencesEntity?>

    @Query("SELECT * FROM user_preferences WHERE deleted_at IS NULL LIMIT 1")
    suspend fun findLive(): UserPreferencesEntity?

    @Query("SELECT * FROM user_preferences WHERE id = :id")
    suspend fun findByIdIncludingDeleted(id: String): UserPreferencesEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(preferences: UserPreferencesEntity)

    @Update
    suspend fun update(preferences: UserPreferencesEntity)
}
