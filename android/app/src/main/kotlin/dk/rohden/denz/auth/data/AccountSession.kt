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
        suspend fun signIn(activity: Activity): AuthResult {
            linkStore.markTokenCleanupPending()
            return authClient.get().signIn(activity)
        }

        suspend fun acquireTokenSilent(): AuthResult = authClient.get().acquireTokenSilent()

        /** Best effort: after a failure the pending record stays, so the account is removed later. */
        suspend fun remove() {
            try {
                authClient.get().signOut()
                linkStore.clearTokenCleanupPending()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                // Kept pending.
            }
        }
    }
