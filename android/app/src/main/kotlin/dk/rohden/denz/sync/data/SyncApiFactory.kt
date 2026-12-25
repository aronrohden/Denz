package dk.rohden.denz.sync.data

import dk.rohden.denz.auth.data.AccountRepository
import dk.rohden.denz.data.api.SyncApi
import dk.rohden.denz.data.network.denzRetrofit
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.time.Duration

private val SyncCallTimeout = Duration.ofSeconds(30)
private const val UNAUTHORIZED = 401

/** The sync API of one account. */
fun interface SyncApiFactory {
    fun create(accountId: String): SyncApi
}

class HttpSyncApiFactory(
    private val client: OkHttpClient,
    private val account: AccountRepository,
    private val baseUrl: String,
) : SyncApiFactory {
    override fun create(accountId: String): SyncApi =
        denzRetrofit(baseUrl, client.forAccount(account, accountId, baseUrl)).create(SyncApi::class.java)
}

/** The client for calls that work for [accountId] without the user watching. */
fun OkHttpClient.forAccount(
    account: AccountRepository,
    accountId: String,
    baseUrl: String,
): OkHttpClient =
    newBuilder()
        .callTimeout(SyncCallTimeout)
        .addInterceptor(AccountTokenInterceptor(account, accountId, baseUrl))
        .build()

/**
 * Adds the token of [accountId], and no other, to requests to the Denz API. A refused token is renewed once; a 401
 * that is passed on means that only a new sign-in helps.
 */
private class AccountTokenInterceptor(
    private val account: AccountRepository,
    private val accountId: String,
    private val baseUrl: String,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        return if (request.url.toString().startsWith(baseUrl)) authorize(chain, request) else chain.proceed(request)
    }

    private fun authorize(
        chain: Interceptor.Chain,
        request: Request,
    ): Response {
        val token = token(forceRefresh = false) ?: throw IOException("No token")
        val response = chain.proceed(request.authorized(token))
        return if (response.code == UNAUTHORIZED) renew(chain, request, response) else response
    }

    // The refused answer is closed before the renewal, which can take long or throw, and passed on without its body.
    private fun renew(
        chain: Interceptor.Chain,
        request: Request,
        response: Response,
    ): Response {
        val refused = response.newBuilder().body("".toResponseBody()).build()
        response.close()
        return token(forceRefresh = true)?.let { chain.proceed(request.authorized(it)) } ?: refused
    }

    /** Null when only a new sign-in helps. Throws when the run has to try again. */
    private fun token(forceRefresh: Boolean): String? =
        // On an OkHttp dispatcher thread.
        when (val token = runBlocking { account.silentToken(accountId, forceRefresh) }) {
            is AccountRepository.SilentToken.Granted -> token.accessToken
            AccountRepository.SilentToken.NeedsSignIn -> null
            else -> throw IOException("No token")
        }

    private fun Request.authorized(token: String): Request =
        newBuilder().header("Authorization", "Bearer $token").build()
}
