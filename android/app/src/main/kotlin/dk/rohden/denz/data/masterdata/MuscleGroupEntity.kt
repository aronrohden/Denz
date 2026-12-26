package dk.rohden.denz.data.masterdata

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import dk.rohden.denz.data.sync.SyncedRecord
import java.time.Instant

@Entity(tableName = "muscle_group")
data class MuscleGroupEntity(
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
    @ColumnInfo(name = "recovery_seconds")
    val recoverySeconds: Double,
    @ColumnInfo(name = "recovery_seconds_changed_at")
    val recoverySecondsChangedAt: Instant,
    @ColumnInfo(name = "archived")
    val archived: Boolean,
    @ColumnInfo(name = "archived_changed_at")
    val archivedChangedAt: Instant,
    @ColumnInfo(name = "default_key")
    val defaultKey: String?,
    @ColumnInfo(name = "default_key_changed_at")
    val defaultKeyChangedAt: Instant,
) : SyncedRecord
