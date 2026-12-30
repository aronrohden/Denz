package dk.rohden.denz.data.schedule

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import dk.rohden.denz.data.sync.SyncedMetadata
import dk.rohden.denz.data.sync.SyncedRecord
import java.time.Instant

@Entity(tableName = "program_run", indices = [Index("program_id")])
data class ProgramRunEntity(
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
    @ColumnInfo(name = "program_id")
    val programId: String,
    @ColumnInfo(name = "program_id_changed_at")
    val programIdChangedAt: Instant,
    @ColumnInfo(name = "start_day")
    val startDay: Long,
    @ColumnInfo(name = "start_day_changed_at")
    val startDayChangedAt: Instant,
) : SyncedRecord

internal fun ProgramRunEntity.withMetadata(metadata: SyncedMetadata) =
    copy(updatedAt = metadata.updatedAt, deletedAt = metadata.deletedAt, localRevision = metadata.localRevision)
