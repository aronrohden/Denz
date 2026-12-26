package dk.rohden.denz.data.masterdata

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import dk.rohden.denz.data.sync.SyncedRecord
import java.time.Instant

@Entity(
    tableName = "exercise",
    indices = [
        Index("variation_1_id"),
        Index("variation_2_id"),
        Index("primary_muscle_id"),
        Index("secondary_muscle_id"),
        Index("tertiary_muscle_id"),
    ],
)
data class ExerciseEntity(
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
    @ColumnInfo(name = "movement")
    val movement: String,
    @ColumnInfo(name = "movement_changed_at")
    val movementChangedAt: Instant,
    @ColumnInfo(name = "variation_1_id")
    val variation1Id: String?,
    @ColumnInfo(name = "variation_1_id_changed_at")
    val variation1IdChangedAt: Instant,
    @ColumnInfo(name = "variation_2_id")
    val variation2Id: String?,
    @ColumnInfo(name = "variation_2_id_changed_at")
    val variation2IdChangedAt: Instant,
    @ColumnInfo(name = "also_known_as")
    val alsoKnownAs: String?,
    @ColumnInfo(name = "also_known_as_changed_at")
    val alsoKnownAsChangedAt: Instant,
    @ColumnInfo(name = "icon")
    val icon: String?,
    @ColumnInfo(name = "icon_changed_at")
    val iconChangedAt: Instant,
    @ColumnInfo(name = "tracking_type")
    val trackingType: String,
    @ColumnInfo(name = "tracking_type_changed_at")
    val trackingTypeChangedAt: Instant,
    @ColumnInfo(name = "primary_muscle_id")
    val primaryMuscleId: String?,
    @ColumnInfo(name = "primary_muscle_id_changed_at")
    val primaryMuscleIdChangedAt: Instant,
    @ColumnInfo(name = "secondary_muscle_id")
    val secondaryMuscleId: String?,
    @ColumnInfo(name = "secondary_muscle_id_changed_at")
    val secondaryMuscleIdChangedAt: Instant,
    @ColumnInfo(name = "tertiary_muscle_id")
    val tertiaryMuscleId: String?,
    @ColumnInfo(name = "tertiary_muscle_id_changed_at")
    val tertiaryMuscleIdChangedAt: Instant,
    @ColumnInfo(name = "cooldown_seconds")
    val cooldownSeconds: Double,
    @ColumnInfo(name = "cooldown_seconds_changed_at")
    val cooldownSecondsChangedAt: Instant,
    @ColumnInfo(name = "archived")
    val archived: Boolean,
    @ColumnInfo(name = "archived_changed_at")
    val archivedChangedAt: Instant,
    @ColumnInfo(name = "default_key")
    val defaultKey: String?,
    @ColumnInfo(name = "default_key_changed_at")
    val defaultKeyChangedAt: Instant,
) : SyncedRecord
