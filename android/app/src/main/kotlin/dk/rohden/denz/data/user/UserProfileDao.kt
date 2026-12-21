package dk.rohden.denz.data.user

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface UserProfileDao {
    @Query("SELECT * FROM user_profile WHERE deleted_at IS NULL LIMIT 1")
    fun observeLive(): Flow<UserProfileEntity?>

    @Query("SELECT * FROM user_profile WHERE deleted_at IS NULL LIMIT 1")
    suspend fun findLive(): UserProfileEntity?

    @Query("SELECT * FROM user_profile WHERE id = :id")
    suspend fun findByIdIncludingDeleted(id: String): UserProfileEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(profile: UserProfileEntity)

    @Update
    suspend fun update(profile: UserProfileEntity)
}
