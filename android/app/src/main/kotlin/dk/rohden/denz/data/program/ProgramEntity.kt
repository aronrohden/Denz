package dk.rohden.denz.data.program

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import dk.rohden.denz.data.sync.SyncedMetadata
import dk.rohden.denz.data.sync.SyncedRecord
import java.time.Instant

@Entity(tableName = "program")
data class ProgramEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    override val id: String,
    @ColumnInfo(name = "created_at")
    override val createdAt: Instant,
    @ColumnInfo(name = "updated_at")
    override val updatedAt: Instant,
    @ColumnInfo(name = "deleted_at")
    override val deletedAt: Instant?,
    @ColumnInfo(name = "local_revision")
    override val localRevision: Long,
    @ColumnInfo(name = "synced_revision", defaultValue = "0")
    override val syncedRevision: Long = 0,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "name_changed_at")
    val nameChangedAt: Instant,
    @ColumnInfo(name = "lifecycle")
    val lifecycle: String,
    @ColumnInfo(name = "lifecycle_changed_at")
    val lifecycleChangedAt: Instant,
    @ColumnInfo(name = "credit_name")
    val creditName: String?,
    @ColumnInfo(name = "credit_name_changed_at")
    val creditNameChangedAt: Instant,
    @ColumnInfo(name = "default_key")
    val defaultKey: String?,
    @ColumnInfo(name = "default_key_changed_at")
    val defaultKeyChangedAt: Instant,
) : SyncedRecord

internal fun ProgramEntity.withMetadata(metadata: SyncedMetadata) =
    copy(updatedAt = metadata.updatedAt, deletedAt = metadata.deletedAt, localRevision = metadata.localRevision)
