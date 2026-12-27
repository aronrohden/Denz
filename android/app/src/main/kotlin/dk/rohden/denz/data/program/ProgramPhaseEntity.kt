package dk.rohden.denz.data.program

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import dk.rohden.denz.data.sync.SyncedRecord
import java.time.Instant

@Entity(tableName = "program_phase", indices = [Index("program_id")])
data class ProgramPhaseEntity(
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
    @ColumnInfo(name = "position")
    val position: Int,
    @ColumnInfo(name = "position_changed_at")
    val positionChangedAt: Instant,
    @ColumnInfo(name = "name")
    val name: String?,
    @ColumnInfo(name = "name_changed_at")
    val nameChangedAt: Instant,
    @ColumnInfo(name = "length_kind")
    val lengthKind: String,
    @ColumnInfo(name = "length_kind_changed_at")
    val lengthKindChangedAt: Instant,
    @ColumnInfo(name = "repeat_count")
    val repeatCount: Int?,
    @ColumnInfo(name = "repeat_count_changed_at")
    val repeatCountChangedAt: Instant,
    @ColumnInfo(name = "gap_days")
    val gapDays: Int,
    @ColumnInfo(name = "gap_days_changed_at")
    val gapDaysChangedAt: Instant,
    @ColumnInfo(name = "default_key")
    val defaultKey: String?,
    @ColumnInfo(name = "default_key_changed_at")
    val defaultKeyChangedAt: Instant,
) : SyncedRecord
