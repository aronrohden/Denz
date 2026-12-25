package dk.rohden.denz.auth.data

import dk.rohden.denz.data.api.AccountApi
import dk.rohden.denz.data.api.model.MeResponse

/** Answers "who am I" from the token of [FakeAuthClient], without network. */
class FakeAccountApiFactory : AccountApiFactory {
    override fun create(accessToken: String): AccountApi =
        object : AccountApi {
            override suspend fun getMe(): MeResponse {
                val (userId, hasCloudData) = accessToken.split(':')
                return MeResponse(hasCloudData = hasCloudData.toBoolean(), userId = userId)
            }
        }
}
