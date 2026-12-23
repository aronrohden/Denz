package dk.rohden.denz.auth.data

/** Answers "who am I" from the token of [FakeAuthClient], without network. */
class FakeMeApi : MeApi {
    override suspend fun me(bearer: String): MeResponse {
        val (userId, hasCloudData) = bearer.removePrefix("Bearer ").split(':')
        return MeResponse(userId, hasCloudData.toBoolean())
    }
}
