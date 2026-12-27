package dk.rohden.denz.data.gym

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import dk.rohden.denz.data.sync.SyncedRecord
import java.time.Instant

/** One equipment type at a gym. Its id is derived from the two, and it is deleted only together with its gym. */
@Entity(tableName = "gym_equipment", indices = [Index("gym_id"), Index("equipment_id")])
data class GymEquipmentEntity(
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
    @ColumnInfo(name = "gym_id")
    val gymId: String,
    @ColumnInfo(name = "gym_id_changed_at")
    val gymIdChangedAt: Instant,
    @ColumnInfo(name = "equipment_id")
    val equipmentId: String,
    @ColumnInfo(name = "equipment_id_changed_at")
    val equipmentIdChangedAt: Instant,
    @ColumnInfo(name = "available")
    val available: Boolean,
    @ColumnInfo(name = "available_changed_at")
    val availableChangedAt: Instant,
    @ColumnInfo(name = "range_from_kg")
    val rangeFromKg: Double?,
    @ColumnInfo(name = "range_from_kg_changed_at")
    val rangeFromKgChangedAt: Instant,
    @ColumnInfo(name = "range_to_kg")
    val rangeToKg: Double?,
    @ColumnInfo(name = "range_to_kg_changed_at")
    val rangeToKgChangedAt: Instant,
    @ColumnInfo(name = "range_step_kg")
    val rangeStepKg: Double?,
    @ColumnInfo(name = "range_step_kg_changed_at")
    val rangeStepKgChangedAt: Instant,
    @ColumnInfo(name = "bar_weight_kg")
    val barWeightKg: Double?,
    @ColumnInfo(name = "bar_weight_kg_changed_at")
    val barWeightKgChangedAt: Instant,
) : SyncedRecord
