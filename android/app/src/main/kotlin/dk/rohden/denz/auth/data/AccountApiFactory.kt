package dk.rohden.denz.auth.data

import dk.rohden.denz.data.api.AccountApi
import dk.rohden.denz.data.network.denzRetrofit
import okhttp3.OkHttpClient

/**
 * "Who am I" of the Denz API for one token. It is asked before the account is linked, so the token is that of the
 * sign-in in progress.
 */
fun interface AccountApiFactory {
    fun create(accessToken: String): AccountApi
}

class HttpAccountApiFactory(
    private val client: OkHttpClient,
    private val baseUrl: String,
) : AccountApiFactory {
    override fun create(accessToken: String): AccountApi {
        val authorized =
            client
                .newBuilder()
                .addInterceptor { chain ->
                    val request = chain.request().newBuilder().header("Authorization", "Bearer $accessToken")
                    chain.proceed(request.build())
                }.build()
        return denzRetrofit(baseUrl, authorized).create(AccountApi::class.java)
    }
}
