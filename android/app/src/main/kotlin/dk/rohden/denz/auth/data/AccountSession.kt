package dk.rohden.denz.auth.data

import android.app.Activity
import dagger.Lazy
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/** The sign-in component, together with the record that it may hold an account Denz does not use. */
class AccountSession
    @Inject
    constructor(
        private val authClient: Lazy<AuthClient>,
        private val linkStore: AccountLinkStore,
    ) {
        suspend fun signIn(
            activity: Activity,
            loginHint: String? = null,
        ): AuthResult {
            linkStore.setTokenCleanupPending(true)
            return authClient.get().signIn(activity, loginHint)
        }

        /** For a linked device, so no account is left to clean up. */
        suspend fun reauthenticate(
            activity: Activity,
            accountId: String,
            loginHint: String?,
        ): AuthResult = authClient.get().reauthenticate(activity, accountId, loginHint)

        suspend fun acquireTokenSilent(forceRefresh: Boolean = false): AuthResult =
            authClient.get().acquireTokenSilent(forceRefresh)

        suspend fun currentAccountId(): String? = authClient.get().currentAccount()?.objectId

        /** Whether only an interactive sign-in can continue the session of [link]. Renews access when it can. */
        suspend fun hasEnded(link: AccountLink): Boolean =
            try {
                if (currentAccountId() != link.accountId) {
                    true
                } else {
                    acquireTokenSilent()
                    false
                }
            } catch (_: AuthException.UiRequired) {
                true
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                // Offline, or any other failure, does not end the session.
                false
            }

        /** Removes an account that a sign-in or sign-out left behind. */
        suspend fun removeUnlinked() {
            if (linkStore.link() == null && linkStore.tokenCleanupPending()) remove()
        }

        /** Best effort: after a failure the pending record stays, so the account is removed later. */
        suspend fun remove() {
            try {
                authClient.get().signOut()
                linkStore.setTokenCleanupPending(false)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                // Kept pending.
            }
        }
    }
