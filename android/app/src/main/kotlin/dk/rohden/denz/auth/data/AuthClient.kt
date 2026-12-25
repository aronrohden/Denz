package dk.rohden.denz.auth.data

import android.app.Activity

class AuthAccount(
    val objectId: String,
    val tenantId: String,
    val username: String?,
)

class AuthResult(
    val account: AuthAccount,
    val accessToken: String,
)

/** Why an [AuthClient] call failed. It carries no message or cause, so it cannot put personal data in a log. */
sealed class AuthException : Exception() {
    /** The user left the sign-in page. */
    class Cancelled : AuthException()

    /** Only an interactive sign-in can give a token. */
    class UiRequired : AuthException()

    class Network : AuthException()

    class Failed : AuthException()
}

/** The one signed-in account and its tokens. Every call except [signOut] and [currentAccount] may use the network. */
interface AuthClient {
    suspend fun currentAccount(): AuthAccount?

    /** Opens the sign-in page. An account that is still cached is removed first. */
    suspend fun signIn(
        activity: Activity,
        loginHint: String? = null,
    ): AuthResult

    /**
     * As [signIn], but a cached account is kept, so leaving the page keeps its session. An account other than
     * [accountId] that signs in is removed again before this returns; the result still names it.
     */
    suspend fun reauthenticate(
        activity: Activity,
        accountId: String,
        loginHint: String? = null,
    ): AuthResult

    /** With [forceRefresh], a new token also when the cached one looks valid. */
    suspend fun acquireTokenSilent(forceRefresh: Boolean = false): AuthResult

    /** Removes the account and its tokens from the device; works offline and without an account. */
    suspend fun signOut()
}
