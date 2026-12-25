package dk.rohden.denz.account.data

import dk.rohden.denz.auth.data.AccountRepository
import dk.rohden.denz.data.api.AccountDeletionApi
import dk.rohden.denz.data.network.denzRetrofit
import dk.rohden.denz.sync.data.forAccount
import okhttp3.OkHttpClient

/** The deletion operation of one account. */
fun interface AccountDeletionApiFactory {
    fun create(accountId: String): AccountDeletionApi
}

class HttpAccountDeletionApiFactory(
    private val client: OkHttpClient,
    private val account: AccountRepository,
    private val baseUrl: String,
) : AccountDeletionApiFactory {
    override fun create(accountId: String): AccountDeletionApi =
        denzRetrofit(baseUrl, client.forAccount(account, accountId, baseUrl)).create(AccountDeletionApi::class.java)
}
