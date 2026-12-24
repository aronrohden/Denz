package dk.rohden.denz.sync.data

import dk.rohden.denz.BuildConfig
import dk.rohden.denz.data.api.SyncApi
import dk.rohden.denz.data.api.model.SyncPushRequest
import dk.rohden.denz.data.api.model.SyncPushResult
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.sync.LocalRow
import dk.rohden.denz.data.sync.SINGLETON_ID
import dk.rohden.denz.data.sync.SyncEntityType
import dk.rohden.denz.data.sync.SyncMerge
import dk.rohden.denz.data.sync.SyncRegistry
import dk.rohden.denz.data.sync.SyncRow
import dk.rohden.denz.data.sync.SyncRowStore
import dk.rohden.denz.data.sync.isNeverSent
import dk.rohden.denz.data.sync.toWire
import dk.rohden.denz.data.user.LocalUserRepository
import dk.rohden.denz.di.IdGenerator
import java.time.Clock
import java.time.Duration
import dk.rohden.denz.data.api.model.SyncRow as WireRow

private const val PUSH_BATCH = 30
private const val PULL_PAGE = 100
private const val MAX_ROUNDS = 3
private val RunBudget = Duration.ofMinutes(8)

private class Outgoing(
    val type: SyncEntityType,
    val localId: String,
    val revision: Long,
    val sent: SyncRow,
)

/** The push and pull loops of one run. Each request's answer is stored in one guarded transaction. */
internal class SyncTransfer(
    private val run: SyncRun,
    private val api: SyncApi,
    private val database: DenzDatabase,
    private val registry: SyncRegistry,
    private val store: SyncRowStore,
    private val localUser: LocalUserRepository,
    private val clock: Clock,
    private val idGenerator: IdGenerator,
    private val undoWindow: Duration,
) {
    private val deadline = clock.instant().plus(RunBudget)

    /** When the first of the deletions held back for their undo may be sent, in epoch milliseconds. */
    var heldUntil: Long? = null
        private set

    suspend fun transfer() {
        var rounds = 0
        do {
            push()
            pull()
            rounds++
        } while (rounds < MAX_ROUNDS && run.guarded { select(exclude = emptySet()).isNotEmpty() })
    }

    private suspend fun push() {
        val sent = mutableSetOf<Pair<String, String>>()
        var answered = false
        while (true) {
            val batch = run.guarded { select(exclude = sent) }
            // Only the answer to a push tells that the server changed, so refused rows alone send an empty one.
            if (batch.isEmpty() && (answered || run.guarded { database.syncStateDao().rejections().isEmpty() })) return
            checkBudget()
            val response = api.pushSyncRows(SyncPushRequest(batch.map { it.sent.toApi() }))
            check(response.results.size == batch.size) { "Not one result per row" }
            run.guarded {
                batch.zip(response.results).forEach { (item, result) ->
                    acknowledge(item, result, response.registryVersion)
                }
                database.syncStateDao().removeRejectionsOfOtherServers(response.registryVersion)
            }
            answered = true
            sent += batch.map { it.type.code to it.localId }
        }
    }

    private suspend fun pull() {
        do {
            val cursor = run.guarded { it.cursor }
            checkBudget()
            val page = api.pullSyncRows(cursor.ifEmpty { null }, PULL_PAGE)
            run.guarded { state ->
                page.rows.forEach { apply(it) }
                database.syncStateDao().save(state.copy(cursor = page.nextCursor))
            }
        } while (page.hasMore)
    }

    private fun checkBudget() {
        if (clock.instant() >= deadline) throw SyncStopped(SyncOutcome.CONTINUE)
    }

    // The next rows to send, in registry order. Rows that are never sent count as synced from here on.
    private suspend fun select(exclude: Set<Pair<String, String>>): List<Outgoing> {
        val rejected = currentRejections()
        val now = clock.millis()
        val batch = mutableListOf<Outgoing>()
        for (type in registry.types) {
            if (batch.size == PUSH_BATCH) break
            val kept = mutableListOf<LocalRow>()
            val deletedAhead = mutableListOf<String>()
            store.forEachDirty(type) { row ->
                val key = type.code to row.id
                // A deletion time ahead of the clock, as after a correction, would hold for longer than one window.
                val holdEnd = row.deletedAt?.let { minOf(it, now) + undoWindow.toMillis() }
                // The account's singletons are never deleted, so a deleted local one is not sent.
                if (row.isNeverSent(type)) {
                    kept += row
                } else if (holdEnd != null && now < holdEnd) {
                    if (checkNotNull(row.deletedAt) > now) deletedAhead += row.id
                    heldUntil = minOf(holdEnd, heldUntil ?: holdEnd)
                } else if (key !in exclude && key !in rejected) {
                    batch += Outgoing(type, row.id, row.localRevision, row.toWire(type))
                }
                batch.size < PUSH_BATCH
            }
            kept.forEach { store.markSynced(type, it.id, it.localRevision) }
            deletedAhead.forEach { store.limitDeletionTime(type, it, now) }
        }
        return batch
    }

    // A refusal lasts until the row or the app changes; then it is dropped and the row is sent again.
    private suspend fun currentRejections(): Set<Pair<String, String>> {
        val dao = database.syncStateDao()
        val (current, outdated) =
            dao.rejections().partition { rejection ->
                val row = registry.find(rejection.type)?.let { store.find(it, rejection.id) }
                row != null &&
                    row.isDirty &&
                    row.localRevision == rejection.revision &&
                    rejection.appVersionCode == BuildConfig.VERSION_CODE
            }
        outdated.forEach { dao.removeRejection(it.type, it.id) }
        return current.mapTo(mutableSetOf()) { it.type to it.id }
    }

    private suspend fun acknowledge(
        item: Outgoing,
        result: SyncPushResult,
        registryVersion: String,
    ) {
        check(result.type == item.sent.type && result.id == item.sent.id) { "A result of another row" }
        val dao = database.syncStateDao()
        val answer = result.row.takeIf { result.status == SyncPushResult.Status.accepted }
        if (answer == null) {
            dao.reject(
                SyncRejectionEntity(
                    type = item.type.code,
                    id = item.localId,
                    revision = item.revision,
                    code = result.code.orEmpty(),
                    registryVersion = registryVersion,
                    appVersionCode = BuildConfig.VERSION_CODE,
                ),
            )
            return
        }
        dao.removeRejection(item.type.code, item.localId)
        val local = store.find(item.type, item.localId) ?: return
        val merged =
            SyncMerge.acknowledge(item.type, local, item.sent, item.revision, answer.toSyncRow(item.type))
        if (merged != local) store.update(item.type, merged)
    }

    // Types and fields of a newer app version are left alone; the next version fetches them again.
    private suspend fun apply(row: WireRow) {
        val type = registry.find(row.type) ?: return
        if (type.singleton) {
            if (row.id != SINGLETON_ID) return
            localUser.ensureLocalUserInTransaction()
        }
        val server = row.toSyncRow(type)
        val local = if (type.singleton) store.findLive(type) else store.find(type, row.id)
        if (local == null) {
            val id = if (type.singleton) idGenerator.newId() else row.id
            store.insert(type, SyncMerge.received(type, id, server))
        } else {
            val merged = SyncMerge.applyPulled(type, local, server)
            if (merged != local) store.update(type, merged)
        }
    }
}
