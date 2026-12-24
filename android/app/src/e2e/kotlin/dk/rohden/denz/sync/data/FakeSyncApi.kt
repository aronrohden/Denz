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
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException
import java.time.Clock

private const val CLOUD_NAME = "Eva"
private const val CLOUD_TIME = 1L
private const val CLOUD_CURSOR = "cloud"

/**
 * The sync API of the e2e build, in process: it accepts everything, cannot be reached while the device is offline, and
 * holds a display name for an account that signed in with cloud data.
 */
class FakeSyncApi(
    private val account: AccountRepository,
    private val accountId: String,
    private val networkMonitor: NetworkMonitor,
    private val clock: Clock,
) : SyncApi {
    override suspend fun pushSyncRows(syncPushRequest: SyncPushRequest): SyncPushResponse {
        requireNetwork()
        return SyncPushResponse(
            registryVersion = "e2e",
            results =
                syncPushRequest.rows.map {
                    SyncPushResult(id = it.id, status = SyncPushResult.Status.accepted, type = it.type, row = it)
                },
            serverTime = clock.millis(),
        )
    }

    override suspend fun pullSyncRows(
        cursor: String?,
        limit: Int?,
    ): SyncPullResponse {
        requireNetwork()
        return SyncPullResponse(
            hasMore = false,
            nextCursor = CLOUD_CURSOR,
            rows = if (cursor == null && hasCloudData()) listOf(cloudProfile()) else emptyList(),
            serverTime = clock.millis(),
        )
    }

    private fun requireNetwork() {
        if (!networkMonitor.isOnline()) throw IOException("Offline")
    }

    // FakeAuthClient puts it at the end of its token.
    private suspend fun hasCloudData(): Boolean =
        (account.silentToken(accountId) as? AccountRepository.SilentToken.Granted)?.accessToken?.endsWith(":true") ==
            true

    private fun cloudProfile() =
        SyncRow(
            createdAt = CLOUD_TIME,
            deletedAt = null,
            fields = mapOf("display_name" to SyncField(t = CLOUD_TIME, v = JsonPrimitive(CLOUD_NAME))),
            id = "self",
            type = "user_profile",
        )
}
