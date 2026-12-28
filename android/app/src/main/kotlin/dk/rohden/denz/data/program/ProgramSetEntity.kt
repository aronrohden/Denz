package dk.rohden.denz.data.program

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import dk.rohden.denz.data.sync.SyncedRecord
import java.time.Instant

@Entity(tableName = "program_set", indices = [Index("program_id"), Index("block_id")])
data class ProgramSetEntity(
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
    @ColumnInfo(name = "block_id")
    val blockId: String,
    @ColumnInfo(name = "block_id_changed_at")
    val blockIdChangedAt: Instant,
    @ColumnInfo(name = "position")
    val position: Int,
    @ColumnInfo(name = "position_changed_at")
    val positionChangedAt: Instant,
    @ColumnInfo(name = "kind")
    val kind: String,
    @ColumnInfo(name = "kind_changed_at")
    val kindChangedAt: Instant,
    @ColumnInfo(name = "reps")
    val reps: Int?,
    @ColumnInfo(name = "reps_changed_at")
    val repsChangedAt: Instant,
    @ColumnInfo(name = "weight_kg")
    val weightKg: Double?,
    @ColumnInfo(name = "weight_kg_changed_at")
    val weightKgChangedAt: Instant,
    @ColumnInfo(name = "duration_seconds")
    val durationSeconds: Double?,
    @ColumnInfo(name = "duration_seconds_changed_at")
    val durationSecondsChangedAt: Instant,
    @ColumnInfo(name = "distance_m")
    val distanceM: Double?,
    @ColumnInfo(name = "distance_m_changed_at")
    val distanceMChangedAt: Instant,
    @ColumnInfo(name = "cooldown_seconds")
    val cooldownSeconds: Double?,
    @ColumnInfo(name = "cooldown_seconds_changed_at")
    val cooldownSecondsChangedAt: Instant,
    @ColumnInfo(name = "default_key")
    val defaultKey: String?,
    @ColumnInfo(name = "default_key_changed_at")
    val defaultKeyChangedAt: Instant,
) : SyncedRecord
