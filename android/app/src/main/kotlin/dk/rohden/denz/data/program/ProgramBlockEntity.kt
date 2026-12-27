package dk.rohden.denz.data.program

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import dk.rohden.denz.data.sync.SyncedRecord
import java.time.Instant

@Entity(tableName = "program_block", indices = [Index("program_id"), Index("session_id"), Index("exercise_id")])
data class ProgramBlockEntity(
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
    @ColumnInfo(name = "session_id")
    val sessionId: String,
    @ColumnInfo(name = "session_id_changed_at")
    val sessionIdChangedAt: Instant,
    @ColumnInfo(name = "position")
    val position: Int,
    @ColumnInfo(name = "position_changed_at")
    val positionChangedAt: Instant,
    @ColumnInfo(name = "exercise_id")
    val exerciseId: String,
    @ColumnInfo(name = "exercise_id_changed_at")
    val exerciseIdChangedAt: Instant,
    @ColumnInfo(name = "option_id")
    val optionId: String?,
    @ColumnInfo(name = "option_id_changed_at")
    val optionIdChangedAt: Instant,
    @ColumnInfo(name = "notes")
    val notes: String?,
    @ColumnInfo(name = "notes_changed_at")
    val notesChangedAt: Instant,
    @ColumnInfo(name = "customised")
    val customised: Boolean,
    @ColumnInfo(name = "customised_changed_at")
    val customisedChangedAt: Instant,
    @ColumnInfo(name = "default_key")
    val defaultKey: String?,
    @ColumnInfo(name = "default_key_changed_at")
    val defaultKeyChangedAt: Instant,
) : SyncedRecord
