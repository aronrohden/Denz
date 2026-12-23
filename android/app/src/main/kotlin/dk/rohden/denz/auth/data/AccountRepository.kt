package dk.rohden.denz.auth.data

import android.app.Activity
import dk.rohden.denz.data.network.NetworkMonitor
import dk.rohden.denz.di.ApplicationScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The one account state of the device. It comes from [AccountLinkStore] alone, so creating this starts no sign-in or
 * network work: the sign-in component and the API client are only built when the user asks to sign in.
 */
@Singleton
class AccountRepository
    @Inject
    constructor(
        private val session: AccountSession,
        private val firstSignIn: FirstSignIn,
        private val networkMonitor: NetworkMonitor,
        private val linkStore: AccountLinkStore,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
        private val mutableState = MutableStateFlow<AccountState>(AccountState.Loading)
        val state: StateFlow<AccountState> = mutableState.asStateFlow()

        private val mutableMessage = MutableStateFlow<AccountState.Message?>(null)
        val message: StateFlow<AccountState.Message?> = mutableMessage.asStateFlow()

        private val messageIds = AtomicLong()
        private val signingIn = AtomicBoolean()
        private val authMutex = Mutex()

        // Completed the passcode step in this process but is not linked, so it needs no new passcode.
        @Volatile
        private var unlinked: AuthAccount? = null

        init {
            scope.launch {
                val link = linkStore.link()
                mutableState.value = link?.let { AccountState.SignedIn(it.username) } ?: AccountState.SignedOut
            }
        }

        /** Opens the sign-in page. Ignored unless the device is signed out. */
        fun signIn(activity: Activity) =
            start {
                unlinked = null
                session.signIn(activity)
            }

        /** As [signIn], but without a new passcode when the last attempt got past it. */
        fun retry(activity: Activity) =
            start {
                if (unlinked != null) {
                    try {
                        mutableState.value = AccountState.SigningIn
                        return@start session.acquireTokenSilent()
                    } catch (_: AuthException.UiRequired) {
                        mutableState.value = AccountState.SignedOut
                        unlinked = null
                    }
                }
                session.signIn(activity)
            }

        fun messageHandled(id: Long) {
            mutableMessage.update { if (it?.id == id) null else it }
        }

        fun useCloudData() = choose(AccountState.Prompt.CloudOrStay) { firstSignIn.replaceLocalData(it) }

        fun useWithThisAccount() = choose(AccountState.Prompt.UseOtherAccountData, firstSignIn::link)

        /** Also the result of dismissing a prompt. Leaves the link and the local data as they are. */
        fun staySignedOut() {
            val deciding = mutableState.value as? AccountState.Deciding ?: return
            if (!mutableState.compareAndSet(deciding, AccountState.SignedOut)) return
            unlinked = null
            scope.launch { authMutex.withLock { session.remove() } }
        }

        private fun start(authenticate: suspend () -> AuthResult) {
            if (mutableState.value != AccountState.SignedOut || !signingIn.compareAndSet(false, true)) return
            mutableMessage.value = null
            scope.launch {
                try {
                    authMutex.withLock {
                        if (!networkMonitor.isOnline()) {
                            fail(AccountState.MessageKind.Offline)
                        } else {
                            reportingFailure {
                                val result = authenticate()
                                unlinked = result.account
                                mutableState.value = AccountState.SigningIn
                                show(firstSignIn.decide(result))
                            }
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
            if (!mutableState.compareAndSet(AccountState.Deciding(prompt), AccountState.SigningIn)) return
            scope.launch { reportingFailure { show(apply(account)) } }
        }

        private fun show(result: FirstSignIn.Result) {
            when (result) {
                is FirstSignIn.Result.Linked -> {
                    unlinked = null
                    mutableState.value = AccountState.SignedIn(result.account.username)
                    if (result.removalIncomplete) {
                        fail(AccountState.MessageKind.RemovalIncomplete, state = mutableState.value)
                    }
                }

                is FirstSignIn.Result.Ask -> {
                    mutableState.value = AccountState.Deciding(result.prompt)
                }

                FirstSignIn.Result.CloudUnavailable -> {
                    fail(AccountState.MessageKind.CloudUnavailable)
                }

                FirstSignIn.Result.AccountMismatch -> {
                    unlinked = null
                    fail(AccountState.MessageKind.Failed)
                }
            }
        }

        private suspend fun reportingFailure(block: suspend () -> Unit) {
            try {
                block()
            } catch (_: AuthException.Cancelled) {
                mutableState.value = AccountState.SignedOut
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                fail(AccountState.MessageKind.Failed)
            }
        }

        private fun fail(
            kind: AccountState.MessageKind,
            state: AccountState = AccountState.SignedOut,
        ) {
            mutableState.value = state
            mutableMessage.value = AccountState.Message(messageIds.incrementAndGet(), kind)
        }
    }
