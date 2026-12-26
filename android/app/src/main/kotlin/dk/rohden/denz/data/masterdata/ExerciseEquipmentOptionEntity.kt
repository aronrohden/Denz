package dk.rohden.denz.data.masterdata

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import dk.rohden.denz.data.sync.SyncedRecord
import java.time.Instant

@Entity(tableName = "exercise_equipment_option", indices = [Index("exercise_id"), Index("equipment_id")])
data class ExerciseEquipmentOptionEntity(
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
    @ColumnInfo(name = "exercise_id")
    val exerciseId: String,
    @ColumnInfo(name = "exercise_id_changed_at")
    val exerciseIdChangedAt: Instant,
    @ColumnInfo(name = "equipment_id")
    val equipmentId: String,
    @ColumnInfo(name = "equipment_id_changed_at")
    val equipmentIdChangedAt: Instant,
    @ColumnInfo(name = "convention")
    val convention: String,
    @ColumnInfo(name = "convention_changed_at")
    val conventionChangedAt: Instant,
    @ColumnInfo(name = "position")
    val position: Int,
    @ColumnInfo(name = "position_changed_at")
    val positionChangedAt: Instant,
    @ColumnInfo(name = "pb_min_reps")
    val pbMinReps: Int?,
    @ColumnInfo(name = "pb_min_reps_changed_at")
    val pbMinRepsChangedAt: Instant,
    @ColumnInfo(name = "pb_min_distance_m")
    val pbMinDistanceM: Double?,
    @ColumnInfo(name = "pb_min_distance_m_changed_at")
    val pbMinDistanceMChangedAt: Instant,
    @ColumnInfo(name = "archived")
    val archived: Boolean,
    @ColumnInfo(name = "archived_changed_at")
    val archivedChangedAt: Instant,
    @ColumnInfo(name = "default_key")
    val defaultKey: String?,
    @ColumnInfo(name = "default_key_changed_at")
    val defaultKeyChangedAt: Instant,
) : SyncedRecord

/** An option with what of its equipment type is shown. */
data class OptionWithEquipment(
    @Embedded
    val option: ExerciseEquipmentOptionEntity,
    @ColumnInfo(name = "equipment_name")
    val equipmentName: String,
    @ColumnInfo(name = "equipment_show_in_name")
    val equipmentShowInName: Boolean,
    @ColumnInfo(name = "equipment_archived")
    val equipmentArchived: Boolean,
)
