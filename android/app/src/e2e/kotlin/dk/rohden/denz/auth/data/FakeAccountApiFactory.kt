package dk.rohden.denz.auth.data

import dk.rohden.denz.data.api.AccountApi
import dk.rohden.denz.data.api.model.MeResponse
import dk.rohden.denz.data.network.accountGone

// The part of FakeAuthClient's token that says the account is deleted.
private const val ACCOUNT_GONE = 3

/** Answers "who am I" from the token of [FakeAuthClient], without network. */
class FakeAccountApiFactory : AccountApiFactory {
    override fun create(accessToken: String): AccountApi =
        object : AccountApi {
            override suspend fun getMe(): MeResponse {
                val token = accessToken.split(':')
                if (token[ACCOUNT_GONE].toBoolean()) throw accountGone()
                val (userId, hasCloudData) = token
                return MeResponse(hasCloudData = hasCloudData.toBoolean(), userId = userId)
            }
        }
}
