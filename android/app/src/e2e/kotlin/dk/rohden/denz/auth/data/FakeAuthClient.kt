package dk.rohden.denz.auth.data

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import dk.rohden.denz.BuildConfig
import dk.rohden.denz.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Launch arguments of a journey: which account signs in, whether it has cloud data, whether the cloud refuses its
 * changes, and whether the account is already deleted or gets deleted on another device.
 */
private const val ACCOUNT_ARGUMENT = "fakeAccount"
private const val CLOUD_DATA_ARGUMENT = "fakeCloudData"
private const val REFUSE_CHANGES_ARGUMENT = "fakeRefuseChanges"
private const val ACCOUNT_GONE_ARGUMENT = "fakeAccountGone"
private const val DELETED_ELSEWHERE_ARGUMENT = "fakeDeletedElsewhere"
private const val DEFAULT_ACCOUNT = "a"
private const val NAME_KEY = "name"

// In the order the fake Denz APIs read them from the token.
private val TOKEN_ARGUMENTS =
    listOf(CLOUD_DATA_ARGUMENT, REFUSE_CHANGES_ARGUMENT, ACCOUNT_GONE_ARGUMENT, DELETED_ELSEWHERE_ARGUMENT)

/**
 * Stands in for MSAL in the e2e build. It needs no network and, like MSAL, keeps its account across restarts.
 */
class FakeAuthClient
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) : AuthClient {
        override suspend fun currentAccount(): AuthAccount? = stored { it.account() }

        override suspend fun signIn(
            activity: Activity,
            loginHint: String?,
        ): AuthResult {
            val name = activity.accountName()
            val flags = TOKEN_ARGUMENTS.associateWith { activity.intent.getBooleanExtra(it, false) }
            return stored { preferences ->
                preferences.edit(commit = true) {
                    putString(NAME_KEY, name)
                    flags.forEach { (argument, value) -> putBoolean(argument, value) }
                }
                preferences.result()
            }
        }

        override suspend fun reauthenticate(
            activity: Activity,
            accountId: String,
            loginHint: String?,
        ): AuthResult {
            val other = account(activity.accountName())
            // As MSAL's adapter, another account is not kept.
            return if (other.objectId == accountId) signIn(activity, loginHint) else AuthResult(other, other.objectId)
        }

        override suspend fun acquireTokenSilent(forceRefresh: Boolean): AuthResult = stored { it.result() }

        override suspend fun signOut() {
            stored { it.edit(commit = true) { clear() } }
        }

        private suspend fun <T> stored(block: (SharedPreferences) -> T): T =
            withContext(ioDispatcher) {
                block(context.getSharedPreferences("fake_account", Context.MODE_PRIVATE))
            }

        private fun SharedPreferences.account(): AuthAccount? = getString(NAME_KEY, null)?.let(::account)

        private fun Activity.accountName() = intent.getStringExtra(ACCOUNT_ARGUMENT) ?: DEFAULT_ACCOUNT

        private fun account(name: String) = AuthAccount("e2e-$name", BuildConfig.TENANT_ID, "$name@example.com")

        // The token tells the fake Denz APIs how to answer for the account.
        private fun SharedPreferences.result(): AuthResult {
            val account = account() ?: throw AuthException.UiRequired()
            val flags = TOKEN_ARGUMENTS.map { getBoolean(it, false) }
            return AuthResult(account, (listOf(account.objectId) + flags).joinToString(":"))
        }
    }
