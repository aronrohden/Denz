package dk.rohden.denz.sync.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** Device-local bookkeeping of sync, one row. Never synced; removed with the rest of the local data. */
@Entity(tableName = "sync_state")
data class SyncStateEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: Int = 0,
    @ColumnInfo(name = "account_id")
    val accountId: String,
    @ColumnInfo(name = "bound_at")
    val boundAt: Long,
    @ColumnInfo(name = "cursor")
    val cursor: String,
    @ColumnInfo(name = "registry_hash")
    val registryHash: String,
    @ColumnInfo(name = "last_success_at")
    val lastSuccessAt: Long? = null,
    @ColumnInfo(name = "last_attempt_at")
    val lastAttemptAt: Long? = null,
    @ColumnInfo(name = "consecutive_failures")
    val consecutiveFailures: Int = 0,
    @ColumnInfo(name = "last_error")
    val lastError: String? = null,
)

/** A row the server refused, at the revision that was sent. [id] is the local row id. */
@Entity(tableName = "sync_rejection", primaryKeys = ["type", "id"])
data class SyncRejectionEntity(
    @ColumnInfo(name = "type")
    val type: String,
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "revision")
    val revision: Long,
    @ColumnInfo(name = "code")
    val code: String,
    @ColumnInfo(name = "registry_version")
    val registryVersion: String,
    @ColumnInfo(name = "app_version_code")
    val appVersionCode: Int,
)

@Dao
interface SyncStateDao {
    @Query("SELECT * FROM sync_state WHERE id = 0")
    suspend fun find(): SyncStateEntity?

    @Query("SELECT * FROM sync_state WHERE id = 0")
    fun observe(): Flow<SyncStateEntity?>

    @Query("SELECT COUNT(*) FROM sync_rejection")
    fun observeRejectionCount(): Flow<Int>

    @Upsert
    suspend fun save(state: SyncStateEntity)

    @Query("SELECT * FROM sync_rejection")
    suspend fun rejections(): List<SyncRejectionEntity>

    @Upsert
    suspend fun reject(rejection: SyncRejectionEntity)

    @Query("DELETE FROM sync_rejection WHERE type = :type AND id = :id")
    suspend fun removeRejection(
        type: String,
        id: String,
    )

    @Query("DELETE FROM sync_rejection WHERE registry_version != :registryVersion")
    suspend fun removeRejectionsOfOtherServers(registryVersion: String)

    @Query("DELETE FROM sync_rejection")
    suspend fun clearRejections()

    @Query("DELETE FROM sync_state")
    suspend fun clearState()

    /** Forgets the account that sync was bound to, so that the next one gets all local data. */
    @Transaction
    suspend fun clearAll() {
        clearState()
        clearRejections()
    }
}
