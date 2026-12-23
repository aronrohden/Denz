package dk.rohden.denz.auth.data

import android.app.Activity
import dk.rohden.denz.data.network.NetworkMonitor
import dk.rohden.denz.data.user.LocalDataWiper
import dk.rohden.denz.data.user.WipeResult
import dk.rohden.denz.di.ApplicationScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The one account state of the device. It comes from [AccountLinkStore] alone, so creating this starts no sign-in or
 * network work: the sign-in component and the API client are only built when they are needed.
 */
@Singleton
class AccountRepository
    @Inject
    constructor(
        private val session: AccountSession,
        firstSignIn: FirstSignIn,
        networkMonitor: NetworkMonitor,
        private val linkStore: AccountLinkStore,
        private val localDataWiper: LocalDataWiper,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
        private val status = AccountStatus()
        private val signIns = AccountSignIn(status, session, firstSignIn, networkMonitor, linkStore, scope)

        val state: StateFlow<AccountState> = status.state.asStateFlow()
        val message: StateFlow<AccountState.Message?> = status.message.asStateFlow()

        private val signingOut = AtomicBoolean()
        private val sessionChecked = AtomicBoolean()

        init {
            scope.launch {
                val link = linkStore.link()
                status.state.value = link?.let { AccountState.SignedIn(it.username) } ?: AccountState.SignedOut
            }
            scope.launch {
                localDataWiper.recoveryFailed.first { it }
                status.post(AccountState.MessageKind.RemovalIncomplete)
            }
        }

        /** Opens the sign-in page. Ignored unless the device is signed out or the session has ended. */
        fun signIn(activity: Activity) = signIns.signIn(activity)

        /** As [signIn], but without a new passcode when the last attempt got past it. */
        fun retry(activity: Activity) = signIns.retry(activity)

        fun messageHandled(id: Long) = status.messageHandled(id)

        fun useCloudData() = signIns.useCloudData()

        fun useWithThisAccount() = signIns.useWithThisAccount()

        /** Also the result of dismissing a prompt. Leaves the link and the local data as they are. */
        fun staySignedOut() = signIns.staySignedOut()

        /** Works offline. Without [removeData] the local data stays for the next sign-in. */
        fun signOut(removeData: Boolean) {
            val current = status.state.value
            if (current !is AccountState.SignedIn && current !is AccountState.SignInAgain) return
            if (!signingOut.compareAndSet(false, true)) return
            status.message.value = null
            if (removeData) status.state.value = AccountState.SigningOut
            scope.launch {
                try {
                    val incomplete =
                        if (removeData) {
                            localDataWiper.wipe { linkStore.writeSignOut(it) } == WipeResult.INCOMPLETE
                        } else {
                            linkStore.signOutKeepingData()
                            false
                        }
                    status.state.value = AccountState.SignedOut
                    if (incomplete) status.post(AccountState.MessageKind.RemovalIncomplete)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Exception) {
                    // Nothing was stored, so the user is still signed in.
                    status.state.value = current
                    status.post(AccountState.MessageKind.SignOutFailed)
                } finally {
                    signingOut.set(false)
                }
                status.authMutex.withLock { session.removeUnlinked() }
            }
        }

        /**
         * Checks once per process that the session can still be renewed, and removes an account that an interrupted
         * sign-in or sign-out left behind.
         */
        fun profileShown(): Job =
            scope.launch {
                status.state.first { it != AccountState.Loading }
                status.authMutex.withLock {
                    // Read before the link: an account waiting for a choice is still needed.
                    val waiting = signIns.hasUnlinkedAccount
                    val link = linkStore.link()
                    if (link == null) {
                        if (!waiting) session.removeUnlinked()
                    } else if (sessionChecked.compareAndSet(false, true) && session.hasEnded(link)) {
                        status.state.compareAndSet(
                            AccountState.SignedIn(link.username),
                            AccountState.SignInAgain(link.username),
                        )
                    }
                }
            }
    }
