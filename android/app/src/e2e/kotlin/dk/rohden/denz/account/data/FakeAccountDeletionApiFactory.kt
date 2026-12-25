package dk.rohden.denz.account.data

import dk.rohden.denz.data.api.AccountDeletionApi
import dk.rohden.denz.data.api.model.AccountDeletionRequest
import dk.rohden.denz.data.api.model.AccountDeletionResponse

/** A backend that deletes every account at once. */
class FakeAccountDeletionApiFactory : AccountDeletionApiFactory {
    override fun create(accountId: String): AccountDeletionApi =
        object : AccountDeletionApi {
            override suspend fun deleteAccount(
                accountDeletionRequest: AccountDeletionRequest,
            ): AccountDeletionResponse = AccountDeletionResponse(status = "completed", identity = "pending")
        }
}
