package dk.rohden.denz.sync.data

import dk.rohden.denz.data.api.SyncApi
import dk.rohden.denz.data.api.model.SyncPullResponse
import dk.rohden.denz.data.api.model.SyncPushRequest
import dk.rohden.denz.data.api.model.SyncPushResponse
import java.io.IOException

/** A cloud that cannot be reached, so that the e2e build makes no sync requests. */
class FakeSyncApiFactory : SyncApiFactory {
    override fun create(accountId: String): SyncApi =
        object : SyncApi {
            override suspend fun pushSyncRows(syncPushRequest: SyncPushRequest): SyncPushResponse =
                throw IOException("No cloud")

            override suspend fun pullSyncRows(
                cursor: String?,
                limit: Int?,
            ): SyncPullResponse = throw IOException("No cloud")
        }
}
