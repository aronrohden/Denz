package dk.rohden.denz.auth.data

import android.app.Activity
import androidx.datastore.preferences.core.MutablePreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.withLock

/** The new passcode that confirms a deletion, and the state once it has started. */
class AccountDeletionAccess internal constructor(
    private val status: AccountStatus,
    private val session: AccountSession,
    private val linkStore: AccountLinkStore,
) {
    sealed interface Outcome {
        data class Confirmed(
            val accountId: String,
        ) : Outcome

        data object Cancelled : Outcome

        data object DifferentAccount : Outcome

        data object Failed : Outcome
    }

    /** A new passcode for the linked account, which stays linked however it ends. */
    suspend fun reauthenticate(activity: Activity): Outcome =
        status.authMutex.withLock {
            try {
                val link = linkStore.linkOrThrow() ?: return Outcome.Failed
                val result = session.reauthenticate(activity, link.accountId, link.username)
                if (result.account.objectId == link.accountId) {
                    Outcome.Confirmed(link.accountId)
                } else {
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
        status.state.value = AccountState.Deleting()
    }

    fun waitingFor(waitingFor: AccountState.WaitingFor) {
        status.state.update { if (it is AccountState.Deleting) AccountState.Deleting(waitingFor) else it }
    }

    fun post(kind: AccountState.MessageKind) = status.post(kind)

    /**
     * The device is done with the account: signs out of it, remembers it as the one the local data was last used with
     * and ends the pending deletion, together with [alsoStore]. The local data is left as it is. Only a
     * [confirmed] deletion is reported as one.
     */
    suspend fun finished(
        confirmed: Boolean,
        alsoStore: (MutablePreferences) -> Unit,
    ) {
        // So that reading the stored state cannot undo this one.
        status.state.first { it != AccountState.Loading }
        // Held across the change of state, so that no sign-in starts before the account is removed.
        status.authMutex.withLock {
            val message = linkStore.finishDeletion(confirmed, alsoStore)
            session.removeUnlinked()
            status.state.value = AccountState.SignedOut
            message?.let(status::post)
        }
    }
}
