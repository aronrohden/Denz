package dk.rohden.denz.data.masterdata

import androidx.room.withTransaction
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.sync.SyncedMetadata
import dk.rohden.denz.data.sync.SyncedRecord
import dk.rohden.denz.data.sync.deleteRecord
import dk.rohden.denz.data.sync.restoreRecord
import dk.rohden.denz.data.user.LocalUserWriteQueue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Instant

/** A muscle group, equipment type or variation: in use it can only be archived, unused it can also be deleted. */
interface ArchivableItems {
    /** How many exercises that are not deleted use the item. */
    fun observeUsage(id: String): Flow<Int>

    /** The items that an exercise uses. */
    fun observeUsedIds(): Flow<Set<String>>

    fun setArchived(
        id: String,
        archived: Boolean,
    )

    /** False when the item is in use, and therefore stays. */
    suspend fun delete(id: String): Boolean

    /** Undoes [delete]. */
    fun restore(id: String)
}

internal class ItemLifecycle<E : SyncedRecord>(
    private val database: DenzDatabase,
    private val queue: LocalUserWriteQueue,
    private val clock: Clock,
    private val usage: (String) -> Flow<Int>,
    private val usedIds: () -> Flow<List<String>>,
    private val used: suspend (String) -> Boolean,
    private val find: suspend (String) -> E?,
    private val update: suspend (E) -> Unit,
    private val archive: E.(Boolean, Instant) -> E,
    private val withMetadata: E.(SyncedMetadata) -> E,
) : ArchivableItems {
    override fun observeUsage(id: String): Flow<Int> = usage(id).distinctUntilChanged()

    override fun observeUsedIds(): Flow<Set<String>> = usedIds().map { it.toSet() }.distinctUntilChanged()

    override fun setArchived(
        id: String,
        archived: Boolean,
    ) = queue.enqueueTransaction(database) {
        val item = find(id)?.takeIf { it.deletedAt == null } ?: return@enqueueTransaction
        val changed = item.archive(archived, clock.instant())
        if (changed != item) update(changed)
    }

    // Deciding and deleting in one transaction, so that an item that came into use meanwhile stays.
    override suspend fun delete(id: String): Boolean =
        queue.submit {
            database.withTransaction {
                val inUse = used(id)
                if (!inUse) {
                    find(id)?.let { update(it.withMetadata(deleteRecord(it.metadata(), clock.instant()))) }
                }
                !inUse
            }
        }

    override fun restore(id: String) =
        queue.enqueueTransaction(database) {
            val item = find(id) ?: return@enqueueTransaction
            update(item.withMetadata(restoreRecord(item.metadata(), clock.instant())))
        }
}
