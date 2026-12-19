package dk.rohden.denz.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update

@Dao
interface SyncedSampleDao {
    @Query("SELECT * FROM synced_sample WHERE deleted_at IS NULL ORDER BY id")
    suspend fun allLive(): List<SyncedSampleEntity>

    @Query("SELECT COUNT(*) FROM synced_sample WHERE deleted_at IS NULL")
    suspend fun countLive(): Int

    @Query("SELECT * FROM synced_sample WHERE id = :id")
    suspend fun findByIdIncludingDeleted(id: String): SyncedSampleEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(record: SyncedSampleEntity)

    @Update
    suspend fun update(record: SyncedSampleEntity)
}
