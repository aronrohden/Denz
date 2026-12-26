package dk.rohden.denz.data.masterdata

import androidx.room.withTransaction
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.sync.SyncedMetadata
import dk.rohden.denz.data.sync.SyncedRecord
import dk.rohden.denz.data.user.LocalUserWriteQueue
import kotlinx.coroutines.CancellationException

// A write that storage rejects, such as on a full disk, leaves what was stored before.
internal fun LocalUserWriteQueue.enqueueTransaction(
    database: DenzDatabase,
    block: suspend () -> Unit,
) = enqueue { unlessWriteFails { database.withTransaction { block() } } }

/** Null when storage rejects the write. */
internal suspend fun <T> unlessWriteFails(write: suspend () -> T): T? =
    try {
        write()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        null
    }

internal fun SyncedRecord.metadata() =
    SyncedMetadata(id, createdAt, updatedAt, deletedAt, localRevision, syncedRevision)
