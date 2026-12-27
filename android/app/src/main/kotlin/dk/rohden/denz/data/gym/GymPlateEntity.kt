package dk.rohden.denz.data.gym

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import dk.rohden.denz.data.sync.SyncedRecord
import java.time.Instant

/** One plate weight at a gym. Its id is derived from the two, and 0 pairs means that it was removed. */
@Entity(tableName = "gym_plate", indices = [Index("gym_id")])
data class GymPlateEntity(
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
    @ColumnInfo(name = "weight_kg")
    val weightKg: Double,
    @ColumnInfo(name = "weight_kg_changed_at")
    val weightKgChangedAt: Instant,
    @ColumnInfo(name = "pairs")
    val pairs: Int,
    @ColumnInfo(name = "pairs_changed_at")
    val pairsChangedAt: Instant,
) : SyncedRecord
