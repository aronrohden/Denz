package dk.rohden.denz.testing

import dk.rohden.denz.data.api.SyncApi
import dk.rohden.denz.data.api.model.SyncPullResponse
import dk.rohden.denz.data.api.model.SyncPushRequest
import dk.rohden.denz.data.api.model.SyncPushResponse
import dk.rohden.denz.data.api.model.SyncPushResult
import dk.rohden.denz.data.sync.FieldKind
import dk.rohden.denz.data.sync.SyncField
import dk.rohden.denz.data.sync.SyncMerge
import dk.rohden.denz.data.sync.SyncRegistry
import dk.rohden.denz.data.sync.SyncRow
import dk.rohden.denz.sync.data.toApi
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.time.Clock
import java.util.concurrent.CopyOnWriteArrayList
import dk.rohden.denz.data.api.model.SyncRow as WireRow

/** A JSON scalar as the value of a synced field. */
internal fun JsonPrimitive.syncValue(): Any? =
    when {
        this is JsonNull -> null
        isString -> content
        else -> booleanOrNull ?: longOrNull ?: doubleOrNull
    }

/** A request that reached the server: the pushed rows, or none for a pull. */
internal class ServerRequest(
    val accountId: String,
    val pushed: List<WireRow>?,
)

/**
 * The Denz API in memory, merging with the rules the backend uses. Apart from the backend's text rule it checks no
 * row against a registry, so it stores types and fields it does not know, like a backend that is newer than the app.
 */
internal class FakeSyncServer(
    private val clock: Clock,
) {
    private class Stored(
        val row: SyncRow,
        val sequence: Long,
    )

    private val partitions = mutableMapOf<String, MutableMap<Pair<String, String>, Stored>>()
    private var sequence = 0L
    private val registry = SyncRegistry()

    val requests = CopyOnWriteArrayList<ServerRequest>()
    val pushes get() = requests.mapNotNull { it.pushed }

    /** Runs before a request is handled; throwing means it never arrived. */
    var before: suspend (ServerRequest) -> Unit = {}

    /** Runs after a request is handled; throwing means the answer was lost. */
    var after: suspend (ServerRequest) -> Unit = {}

    /** The code to refuse a row with, or null to accept it. */
    var reject: (WireRow) -> String? = { null }

    var registryVersion = "server-version"

    private val deletedAccounts = mutableSetOf<String>()

    /** Removes what is stored for the account and refuses it as gone from then on. */
    fun deleteAccount(accountId: String = ACCOUNT_ID) {
        synchronized(this) {
            partitions.remove(accountId)
            deletedAccounts += accountId
        }
    }

    fun rows(accountId: String = ACCOUNT_ID): List<SyncRow> =
        synchronized(this) {
            partitions[accountId]
                .orEmpty()
                .values
                .map { it.row }
        }

    fun row(
        type: String,
        id: String = "self",
        accountId: String = ACCOUNT_ID,
    ): SyncRow? = rows(accountId).firstOrNull { it.type == type && it.id == id }

    /** Stores a row as if another device had sent it. */
    fun store(
        row: SyncRow,
        accountId: String = ACCOUNT_ID,
    ) {
        synchronized(this) { merge(accountId, row) }
    }

    fun api(accountId: String): SyncApi =
        object : SyncApi {
            override suspend fun pushSyncRows(syncPushRequest: SyncPushRequest): SyncPushResponse =
                handle(ServerRequest(accountId, syncPushRequest.rows)) {
                    val results =
                        syncPushRequest.rows.map { row ->
                            val code = reject(row) ?: textRefusal(row)
                            val merged = if (code == null) merge(accountId, row.toSyncRow()) else null
                            SyncPushResult(
                                id = row.id,
                                status =
                                    if (code == null) {
                                        SyncPushResult.Status.accepted
                                    } else {
                                        SyncPushResult.Status.rejected
                                    },
                                type = row.type,
                                code = code,
                                row = merged?.toApi(),
                            )
                        }
                    SyncPushResponse(
                        registryVersion = registryVersion,
                        results = results,
                        serverTime = clock.millis(),
                    )
                }

            override suspend fun pullSyncRows(
                cursor: String?,
                limit: Int?,
            ): SyncPullResponse =
                handle(ServerRequest(accountId, null)) {
                    val after = cursor?.toLong() ?: 0
                    val changed =
                        partitions[accountId]
                            .orEmpty()
                            .values
                            .filter { it.sequence > after }
                            .sortedBy { it.sequence }
                    val page = changed.take(limit ?: PAGE)
                    SyncPullResponse(
                        hasMore = changed.size > page.size,
                        nextCursor = page.lastOrNull()?.sequence?.toString() ?: cursor.orEmpty(),
                        rows = page.map { it.row.toApi() },
                        serverTime = clock.millis(),
                    )
                }
        }

    private suspend fun <T> handle(
        request: ServerRequest,
        answer: () -> T,
    ): T {
        requests += request
        before(request)
        val result =
            synchronized(this) {
                if (request.accountId in deletedAccounts) throw httpError(GONE)
                answer()
            }
        after(request)
        return result
    }

    private fun merge(
        accountId: String,
        incoming: SyncRow,
    ): SyncRow {
        val partition = partitions.getOrPut(accountId) { mutableMapOf() }
        val key = incoming.type to incoming.id
        val stored = partition[key]?.row
        val merged = SyncMerge.merge(stored, incoming, clock.millis())
        if (merged !== stored) partition[key] = Stored(merged, ++sequence)
        return merged
    }

    // The backend's rule for control characters, for the types it declares.
    private fun textRefusal(row: WireRow): String? {
        val refused =
            registry.find(row.type)?.fields.orEmpty().any { spec ->
                val text = row.fields[spec.name]?.v?.syncValue() as? String
                spec.kind == FieldKind.TEXT &&
                    text.orEmpty().any { it.isISOControl() && !(spec.multiline && (it == '\n' || it == '\r')) }
            }
        return if (refused) "invalid_value" else null
    }

    private fun WireRow.toSyncRow() =
        SyncRow(
            type = type,
            id = id,
            createdAt = createdAt,
            deletedAt = deletedAt,
            fields = fields.mapValues { (_, field) -> SyncField(field.v?.syncValue(), field.t) },
        )

    private companion object {
        const val PAGE = 100
        const val GONE = 410
    }
}
