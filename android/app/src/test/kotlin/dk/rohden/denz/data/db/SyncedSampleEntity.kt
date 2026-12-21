package dk.rohden.denz.data.db

import androidx.room.ColumnInfo
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import dk.rohden.denz.data.sync.SyncedRecord
import java.time.Instant

@Entity(tableName = "synced_sample")
data class SyncedSampleEntity(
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
    @ColumnInfo(name = "label")
    val label: String,
    @ColumnInfo(name = "label_changed_at")
    val labelChangedAt: Instant,
) : SyncedRecord

@Database(entities = [SyncedSampleEntity::class], version = 1, exportSchema = false)
@TypeConverters(InstantConverter::class)
abstract class SyncedSampleDatabase : RoomDatabase() {
    abstract fun syncedSampleDao(): SyncedSampleDao
}
