package dk.rohden.denz.auth.data

import android.app.Activity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.withLock

/** The new passcode that confirms a deletion, and the state once it has started. */
class AccountDeletionAccess internal constructor(
    private val status: AccountStatus,
    private val session: AccountSession,
    private val linkStore: AccountLinkStore,
) {
    enum class Outcome {
        Confirmed,
        Cancelled,
        DifferentAccount,
        Failed,
    }

    /** A new passcode for the linked account, which stays linked however it ends. */
    suspend fun reauthenticate(activity: Activity): Outcome =
        status.authMutex.withLock {
            try {
                val link = linkStore.linkOrThrow() ?: return Outcome.Failed
                if (session.reauthenticate(activity, link.username).account.objectId == link.accountId) {
                    Outcome.Confirmed
                } else {
                    // Only the account that just signed in: MSAL still holds the tokens of the linked one.
                    session.remove()
                    Outcome.DifferentAccount
                }
            } catch (_: AuthException.Cancelled) {
                Outcome.Cancelled
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                Outcome.Failed
            }
        }

    /** The pending deletion is stored. */
    fun deletionStarted() {
        status.state.value = AccountState.Deleting
    }
}
