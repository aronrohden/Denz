package dk.rohden.denz.data.db

import androidx.room.withTransaction
import dk.rohden.denz.data.sync.SyncedMetadata
import dk.rohden.denz.data.sync.changeField
import dk.rohden.denz.data.sync.deleteRecord
import dk.rohden.denz.data.sync.newSyncedMetadata
import dk.rohden.denz.data.sync.restoreRecord
import dk.rohden.denz.di.IdGenerator
import java.time.Instant

class SyncedSampleStore(
    private val database: SyncedSampleDatabase,
) {
    private val dao = database.syncedSampleDao()

    suspend fun create(
        label: String,
        idGenerator: IdGenerator,
        now: Instant,
    ): SyncedSampleEntity =
        database.withTransaction {
            val metadata = newSyncedMetadata(idGenerator.newId(), now)
            val record =
                SyncedSampleEntity(
                    id = metadata.id,
                    createdAt = metadata.createdAt,
                    updatedAt = metadata.updatedAt,
                    deletedAt = metadata.deletedAt,
                    localRevision = metadata.localRevision,
                    syncedRevision = metadata.syncedRevision,
                    label = label,
                    labelChangedAt = now,
                )
            dao.insert(record)
            record
        }

    suspend fun changeLabel(
        id: String,
        label: String,
        now: Instant,
    ) {
        database.withTransaction {
            val record = checkNotNull(dao.findByIdIncludingDeleted(id))
            val change =
                changeField(
                    record.metadata(),
                    record.label,
                    label,
                    record.labelChangedAt,
                    now,
                ) ?: return@withTransaction
            dao.update(
                record.copy(
                    updatedAt = change.metadata.updatedAt,
                    localRevision = change.metadata.localRevision,
                    label = label,
                    labelChangedAt = change.changedAt,
                ),
            )
        }
    }

    suspend fun delete(
        id: String,
        now: Instant,
    ) {
        database.withTransaction {
            val record = checkNotNull(dao.findByIdIncludingDeleted(id))
            val updated = deleteRecord(record.metadata(), now)
            if (updated != record.metadata()) dao.update(record.withMetadata(updated))
        }
    }

    suspend fun restore(
        id: String,
        now: Instant,
    ) {
        database.withTransaction {
            val record = checkNotNull(dao.findByIdIncludingDeleted(id))
            val updated = restoreRecord(record.metadata(), now)
            if (updated != record.metadata()) dao.update(record.withMetadata(updated))
        }
    }

    suspend fun acknowledge(id: String) {
        database.withTransaction {
            val record = checkNotNull(dao.findByIdIncludingDeleted(id))
            dao.update(record.copy(syncedRevision = record.localRevision))
        }
    }
}

private fun SyncedSampleEntity.metadata() =
    SyncedMetadata(
        id = id,
        createdAt = createdAt,
        updatedAt = updatedAt,
        deletedAt = deletedAt,
        localRevision = localRevision,
        syncedRevision = syncedRevision,
    )

private fun SyncedSampleEntity.withMetadata(metadata: SyncedMetadata) =
    copy(
        id = metadata.id,
        createdAt = metadata.createdAt,
        updatedAt = metadata.updatedAt,
        deletedAt = metadata.deletedAt,
        localRevision = metadata.localRevision,
        syncedRevision = metadata.syncedRevision,
    )
