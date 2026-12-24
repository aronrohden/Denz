package dk.rohden.denz.auth.data

import kotlinx.serialization.Serializable
import retrofit2.http.GET
import retrofit2.http.Header

@Serializable
data class MeResponse(
    val userId: String,
    val hasCloudData: Boolean,
)

/** "Who am I" of the Denz API. The token is passed per call, so that where it goes is visible at the call. */
interface MeApi {
    @GET("me")
    suspend fun me(
        @Header("Authorization") bearer: String,
    ): MeResponse
}
