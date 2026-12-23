package dk.rohden.denz.testing

import android.app.Activity
import dk.rohden.denz.BuildConfig
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.auth.data.AuthAccount
import dk.rohden.denz.auth.data.AuthClient
import dk.rohden.denz.auth.data.AuthException
import dk.rohden.denz.auth.data.AuthResult
import dk.rohden.denz.auth.data.MeApi
import dk.rohden.denz.auth.data.MeResponse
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

    val signIns = CopyOnWriteArrayList<Activity>()
    val loginHints = CopyOnWriteArrayList<String?>()
    val silentCalls = MutableStateFlow(0)
    val signOuts = MutableStateFlow(0)

    override suspend fun currentAccount(): AuthAccount? = account.takeIf { signIns.isNotEmpty() }

    override suspend fun signIn(
        activity: Activity,
        loginHint: String?,
    ): AuthResult {
        signIns += activity
        loginHints += loginHint
        signInGate?.await()
        signInFailure?.let { throw it }
        return AuthResult(account, "token-interactive")
    }

    override suspend fun acquireTokenSilent(): AuthResult {
        silentCalls.update { it + 1 }
        silentFailure?.let { throw it }
        if (signIns.isEmpty()) throw AuthException.UiRequired()
        return AuthResult(account, "token-silent")
    }

    override suspend fun signOut() {
        signOutFailure?.let { throw it }
        signOuts.update { it + 1 }
    }
}

internal class FakeMeApi : MeApi {
    var answer: suspend () -> MeResponse = { MeResponse(ACCOUNT_ID, hasCloudData = false) }
    val bearers = CopyOnWriteArrayList<String>()

    override suspend fun me(bearer: String): MeResponse {
        bearers += bearer
        return answer()
    }
}

internal class FakeProfileAccount(
    initial: AccountState = AccountState.SignedOut,
) : ProfileAccount {
    override val state = MutableStateFlow(initial)
    override val message = MutableStateFlow<AccountState.Message?>(null)
    val calls = mutableListOf<String>()
    val activities = mutableListOf<Activity>()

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
}
