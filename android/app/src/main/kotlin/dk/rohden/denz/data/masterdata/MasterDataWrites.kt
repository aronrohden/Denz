package dk.rohden.denz.data.masterdata

import androidx.room.withTransaction
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.sync.SyncedMetadata
import dk.rohden.denz.data.sync.SyncedRecord
import dk.rohden.denz.data.user.LocalUserWriteQueue

internal fun LocalUserWriteQueue.enqueueTransaction(
    database: DenzDatabase,
    block: suspend () -> Unit,
) = enqueue { database.withTransaction { block() } }

internal fun SyncedRecord.metadata() =
    SyncedMetadata(id, createdAt, updatedAt, deletedAt, localRevision, syncedRevision)
