package dk.rohden.denz.sync.data

import dk.rohden.denz.auth.data.AccountRepository
import dk.rohden.denz.data.api.SyncApi
import dk.rohden.denz.data.api.model.SyncField
import dk.rohden.denz.data.api.model.SyncPullResponse
import dk.rohden.denz.data.api.model.SyncPushRequest
import dk.rohden.denz.data.api.model.SyncPushResponse
import dk.rohden.denz.data.api.model.SyncPushResult
import dk.rohden.denz.data.api.model.SyncRow
import dk.rohden.denz.data.network.NetworkMonitor
import dk.rohden.denz.data.network.accountGone
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException
import java.time.Clock

private const val CLOUD_NAME = "Eva"
private const val CLOUD_TIME = 1L
private const val CLOUD_CURSOR = "cloud"

// The parts of FakeAuthClient's token after the account id.
private const val HAS_CLOUD_DATA = 1
private const val REFUSES_CHANGES = 2
private const val DELETED_ELSEWHERE = 4

/**
 * The sync API of the e2e build, in process. It accepts everything, unless the account's changes are to be refused.
 * It cannot be reached while the device is offline, and it holds a display name for an account that signed in with
 * cloud data. For an account that another device deletes, it answers 410 from the first upload of a display name on,
 * so that a journey can sign in before the deletion shows.
 */
class FakeSyncApi(
    private val account: AccountRepository,
    private val accountId: String,
    private val networkMonitor: NetworkMonitor,
    private val clock: Clock,
) : SyncApi {
    override suspend fun pushSyncRows(syncPushRequest: SyncPushRequest): SyncPushResponse {
        requireNetwork()
        val token = token()
        if (token.getOrNull(DELETED_ELSEWHERE).toBoolean() && syncPushRequest.rows.any { it.hasName() }) {
            throw accountGone()
        }
        val refused = token.getOrNull(REFUSES_CHANGES).toBoolean()
        return SyncPushResponse(
            registryVersion = "e2e",
            results = syncPushRequest.rows.map { if (refused) it.refused() else it.accepted() },
            serverTime = clock.millis(),
        )
    }

    private fun SyncRow.hasName() = fields["display_name"]?.v.let { it != null && it != JsonNull }

    private fun SyncRow.accepted() =
        SyncPushResult(id = id, status = SyncPushResult.Status.accepted, type = type, row = this)

    private fun SyncRow.refused() =
        SyncPushResult(id = id, status = SyncPushResult.Status.rejected, type = type, code = "invalid_value")

    override suspend fun pullSyncRows(
        cursor: String?,
        limit: Int?,
    ): SyncPullResponse {
        requireNetwork()
        val fromCloud = cursor == null && token().getOrNull(HAS_CLOUD_DATA).toBoolean()
        return SyncPullResponse(
            hasMore = false,
            nextCursor = CLOUD_CURSOR,
            rows = if (fromCloud) listOf(cloudProfile()) else emptyList(),
            serverTime = clock.millis(),
        )
    }

    private fun requireNetwork() {
        if (!networkMonitor.isOnline()) throw IOException("Offline")
    }

    private suspend fun token(): List<String> =
        (account.silentToken(accountId) as? AccountRepository.SilentToken.Granted)?.accessToken?.split(':').orEmpty()

    private fun cloudProfile() =
        SyncRow(
            createdAt = CLOUD_TIME,
            deletedAt = null,
            fields = mapOf("display_name" to SyncField(t = CLOUD_TIME, v = JsonPrimitive(CLOUD_NAME))),
            id = "self",
            type = "user_profile",
        )
}
