package dk.rohden.denz.testing

import android.app.Activity
import dk.rohden.denz.BuildConfig
import dk.rohden.denz.auth.data.AccountApiFactory
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.auth.data.AuthAccount
import dk.rohden.denz.auth.data.AuthClient
import dk.rohden.denz.auth.data.AuthException
import dk.rohden.denz.auth.data.AuthResult
import dk.rohden.denz.data.api.AccountApi
import dk.rohden.denz.data.api.model.MeResponse
import dk.rohden.denz.profile.ui.ProfileAccount
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.CopyOnWriteArrayList

internal const val ACCOUNT_ID = "account-a"
internal const val OTHER_ACCOUNT_ID = "account-b"
internal const val EMAIL = "aron@example.com"

internal fun account(
    objectId: String = ACCOUNT_ID,
    tenantId: String = BuildConfig.TENANT_ID,
    username: String? = EMAIL,
) = AuthAccount(objectId, tenantId, username)

internal class FakeAuthClient : AuthClient {
    var account = account()
    var signInFailure: Exception? = null
    var silentFailure: Exception? = null
    var signOutFailure: Exception? = null
    var signInGate: CompletableDeferred<Unit>? = null
    var silentGate: CompletableDeferred<Unit>? = null
    var signOutGate: CompletableDeferred<Unit>? = null

    /** Runs when the session is about to be renewed. */
    var onForcedRefresh: () -> Unit = {}

    /** The account and tokens the sign-in component keeps on the device. */
    @Volatile
    var cached: AuthAccount? = null

    private var earlier: AuthAccount? = null

    val signIns = CopyOnWriteArrayList<Activity>()
    val reauthentications = CopyOnWriteArrayList<Activity>()
    val loginHints = CopyOnWriteArrayList<String?>()
    val silentCalls = MutableStateFlow(0)
    val forcedRefreshes = MutableStateFlow(0)
    val signOuts = MutableStateFlow(0)

    override suspend fun currentAccount(): AuthAccount? = cached

    // As MSAL, this removes a cached account before the page opens.
    override suspend fun signIn(
        activity: Activity,
        loginHint: String?,
    ): AuthResult {
        cached = null
        earlier = null
        signIns += activity
        loginHints += loginHint
        signInGate?.await()
        signInFailure?.let { throw it }
        cached = account
        return AuthResult(account, "token-interactive")
    }

    /**
     * As MSAL in single-account mode: the account that signs in becomes the current one, and signing it out again
     * leaves the earlier account, whose tokens were never removed.
     */
    override suspend fun reauthenticate(
        activity: Activity,
        loginHint: String?,
    ): AuthResult {
        reauthentications += activity
        loginHints += loginHint
        signInGate?.await()
        signInFailure?.let { throw it }
        earlier = cached?.takeIf { it.objectId != account.objectId }
        cached = account
        return AuthResult(account, "token-interactive")
    }

    override suspend fun acquireTokenSilent(forceRefresh: Boolean): AuthResult {
        silentCalls.update { it + 1 }
        if (forceRefresh) {
            forcedRefreshes.update { it + 1 }
            onForcedRefresh()
        }
        silentGate?.await()
        silentFailure?.let { throw it }
        val account = cached ?: throw AuthException.UiRequired()
        return AuthResult(account, if (forceRefresh) "token-renewed" else "token-silent")
    }

    override suspend fun signOut() {
        signOutGate?.await()
        signOutFailure?.let { throw it }
        cached = earlier
        earlier = null
        signOuts.update { it + 1 }
    }
}

internal fun meResponse(
    userId: String = ACCOUNT_ID,
    hasCloudData: Boolean = false,
) = MeResponse(hasCloudData = hasCloudData, userId = userId)

internal class FakeMeApi : AccountApiFactory {
    var answer: suspend () -> MeResponse = { meResponse() }
    val bearers = CopyOnWriteArrayList<String>()

    override fun create(accessToken: String): AccountApi =
        object : AccountApi {
            override suspend fun getMe(): MeResponse {
                bearers += "Bearer $accessToken"
                return answer()
            }
        }
}

internal class FakeProfileAccount(
    initial: AccountState = AccountState.SignedOut,
) : ProfileAccount {
    override val state = MutableStateFlow(initial)
    override val message = MutableStateFlow<AccountState.Message?>(null)
    val calls = mutableListOf<String>()
    val activities = mutableListOf<Activity>()
    var shown = 0

    override fun signOut(removeData: Boolean) {
        calls += "signOut removeData=$removeData"
    }

    // Apart from [calls], because every Profile composition reports it.
    override fun profileShown() {
        shown++
    }

    override fun signIn(activity: Activity) {
        activities += activity
        calls += "signIn"
    }

    override fun retry(activity: Activity) {
        activities += activity
        calls += "retry"
    }

    override fun messageHandled(id: Long) {
        calls += "messageHandled $id"
        message.update { if (it?.id == id) null else it }
    }

    override fun useCloudData() {
        calls += "useCloudData"
    }

    override fun useWithThisAccount() {
        calls += "useWithThisAccount"
    }

    override fun staySignedOut() {
        calls += "staySignedOut"
    }

    override fun signInToContinueDeletion(activity: Activity) {
        activities += activity
        calls += "signInToContinueDeletion"
    }

    override fun retryDeletion() {
        calls += "retryDeletion"
    }
}
