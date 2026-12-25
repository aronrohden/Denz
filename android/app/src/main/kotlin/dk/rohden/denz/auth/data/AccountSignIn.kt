package dk.rohden.denz.auth.data

import android.app.Activity
import dk.rohden.denz.data.network.NetworkMonitor
import dk.rohden.denz.sync.data.SyncScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean

/** Signing in: the first time with its prompts, and again after the session ended. */
internal class AccountSignIn(
    private val status: AccountStatus,
    private val session: AccountSession,
    private val firstSignIn: FirstSignIn,
    private val networkMonitor: NetworkMonitor,
    private val linkStore: AccountLinkStore,
    private val syncScheduler: SyncScheduler,
    private val scope: CoroutineScope,
) {
    private val signingIn = AtomicBoolean()

    // Completed the passcode step in this process but is not linked, so it needs no new passcode.
    @Volatile
    private var unlinked: AuthAccount? = null

    /** An account that passed the passcode step is still needed. */
    val hasUnlinkedAccount: Boolean get() = unlinked != null

    fun signIn(activity: Activity) {
        if (status.state.value is AccountState.SignInAgain) {
            signInAgain(activity)
        } else {
            signInFirst {
                unlinked = null
                session.signIn(activity)
            }
        }
    }

    /** As [signIn], but without a new passcode when the last attempt got past it. */
    fun retry(activity: Activity) {
        if (status.state.value is AccountState.SignInAgain) return signInAgain(activity)
        signInFirst {
            if (unlinked != null) {
                try {
                    status.state.value = AccountState.SigningIn
                    return@signInFirst session.acquireTokenSilent()
                } catch (_: AuthException.UiRequired) {
                    status.state.value = AccountState.SignedOut
                    unlinked = null
                }
            }
            session.signIn(activity)
        }
    }

    fun useCloudData() = choose(AccountState.Prompt.CloudOrStay) { firstSignIn.replaceLocalData(it) }

    fun useWithThisAccount() = choose(AccountState.Prompt.UseOtherAccountData, firstSignIn::link)

    fun staySignedOut() {
        val deciding = status.state.value as? AccountState.Deciding ?: return
        if (!status.state.compareAndSet(deciding, AccountState.SignedOut)) return
        unlinked = null
        scope.launch { status.authMutex.withLock { session.remove() } }
    }

    private fun signInFirst(authenticate: suspend () -> AuthResult) {
        if (status.state.value != AccountState.SignedOut) return
        attempt(resetTo = AccountState.SignedOut) {
            val result = authenticate()
            unlinked = result.account
            status.state.value = AccountState.SigningIn
            show(firstSignIn.decide(result))
        }
    }

    // The state stays as it is until the same account is back, and no first-sign-in rules apply.
    private fun signInAgain(activity: Activity) {
        val ended = status.state.value as? AccountState.SignInAgain ?: return
        attempt(resetTo = null) {
            val link = linkStore.linkOrThrow() ?: return@attempt
            val account = session.signIn(activity, link.username).account
            // Signed out while the page was open.
            if (status.state.value != ended) return@attempt
            if (account.objectId == link.accountId) {
                // A sign-out can still land here; then nothing is stored and its state stays.
                if (linkStore.saveIfLinked(account)) {
                    // After the state: in SignInAgain a sync would still be told to sign in.
                    if (status.state.compareAndSet(ended, AccountState.SignedIn(account.username))) {
                        syncScheduler.onSignedIn()
                    }
                }
            } else {
                session.remove()
                status.post(AccountState.MessageKind.DifferentAccount)
            }
        }
    }

    private fun attempt(
        resetTo: AccountState?,
        block: suspend () -> Unit,
    ) {
        if (!signingIn.compareAndSet(false, true)) return
        status.message.value = null
        scope.launch {
            try {
                status.authMutex.withLock {
                    if (!networkMonitor.isOnline()) {
                        status.post(AccountState.MessageKind.Offline)
                    } else {
                        reportingFailure(resetTo, block)
                    }
                }
            } finally {
                signingIn.set(false)
            }
        }
    }

    private fun choose(
        prompt: AccountState.Prompt,
        apply: suspend (AuthAccount) -> FirstSignIn.Result,
    ) {
        val account = unlinked ?: return
        if (!status.state.compareAndSet(AccountState.Deciding(prompt), AccountState.SigningIn)) return
        scope.launch { reportingFailure(AccountState.SignedOut) { show(apply(account)) } }
    }

    private suspend fun show(result: FirstSignIn.Result) {
        when (result) {
            is FirstSignIn.Result.Linked -> {
                unlinked = null
                // Before the state: a sign-out, only taken once it says signed in, then cancels this too.
                syncScheduler.onSignedIn()
                status.state.value = AccountState.SignedIn(result.account.username)
            }

            is FirstSignIn.Result.Ask -> {
                status.state.value = AccountState.Deciding(result.prompt)
            }

            FirstSignIn.Result.CloudUnavailable -> {
                status.state.value = AccountState.SignedOut
                status.post(AccountState.MessageKind.CloudUnavailable)
            }

            FirstSignIn.Result.RemovalPending -> {
                status.state.value = AccountState.SignedOut
                status.post(AccountState.MessageKind.RemovalPending)
            }

            FirstSignIn.Result.AccountMismatch -> {
                unlinked = null
                status.state.value = AccountState.SignedOut
                status.post(AccountState.MessageKind.Failed)
            }

            FirstSignIn.Result.AccountGone -> {
                unlinked = null
                session.remove()
                status.state.value = AccountState.SignedOut
                status.post(AccountState.MessageKind.SignInToDeletedAccount)
            }
        }
    }

    private suspend fun reportingFailure(
        resetTo: AccountState?,
        block: suspend () -> Unit,
    ) {
        try {
            block()
        } catch (_: AuthException.Cancelled) {
            resetTo?.let { status.state.value = it }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            resetTo?.let { status.state.value = it }
            status.post(AccountState.MessageKind.Failed)
        }
    }
}
