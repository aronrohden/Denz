package dk.rohden.denz.data.program

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import dk.rohden.denz.data.sync.SyncedRecord
import java.time.Instant

@Entity(tableName = "program_day", indices = [Index("program_id"), Index("phase_id")])
data class ProgramDayEntity(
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
    @ColumnInfo(name = "phase_id")
    val phaseId: String,
    @ColumnInfo(name = "phase_id_changed_at")
    val phaseIdChangedAt: Instant,
    @ColumnInfo(name = "position")
    val position: Int,
    @ColumnInfo(name = "position_changed_at")
    val positionChangedAt: Instant,
    @ColumnInfo(name = "rest")
    val rest: Boolean,
    @ColumnInfo(name = "rest_changed_at")
    val restChangedAt: Instant,
    @ColumnInfo(name = "default_key")
    val defaultKey: String?,
    @ColumnInfo(name = "default_key_changed_at")
    val defaultKeyChangedAt: Instant,
) : SyncedRecord
