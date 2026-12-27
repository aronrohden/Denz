package dk.rohden.denz.auth.data

import android.app.Activity
import dk.rohden.denz.data.network.NetworkMonitor
import dk.rohden.denz.data.user.LocalDataWiper
import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.sync.data.SyncScheduler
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

private val deletionMessages =
    setOf(AccountState.MessageKind.AccountDeleted, AccountState.MessageKind.DeletedElsewhere)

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
        private val syncScheduler: SyncScheduler,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
        sealed interface SyncAccount {
            data class Linked(
                val accountId: String,
                val signedInAt: Long?,
            ) : SyncAccount

            data object SignedOut : SyncAccount

            /** Linked or not, sync must touch neither the data nor the network. */
            data object RemovalPending : SyncAccount

            /** As [RemovalPending], because the account is being deleted. */
            data object DeletionPending : SyncAccount

            data object Unreadable : SyncAccount
        }

        sealed interface SilentToken {
            class Granted(
                val accessToken: String,
            ) : SilentToken

            data object NeedsSignIn : SilentToken

            data object NetworkError : SilentToken

            /** Another account, or none, is linked now. */
            data object AccountChanged : SilentToken
        }

        private val status = AccountStatus()
        private val sync = AccountSync(status, session, linkStore)
        private val signIns =
            AccountSignIn(status, session, firstSignIn, networkMonitor, linkStore, syncScheduler, scope)

        val state: StateFlow<AccountState> = status.state.asStateFlow()
        val message: StateFlow<AccountState.Message?> = status.message.asStateFlow()

        /** What deleting the account needs of it. */
        val deletion = AccountDeletionAccess(status, session, linkStore)

        private val signingOut = AtomicBoolean()
        private val sessionChecked = AtomicBoolean()

        init {
            scope.launch {
                val link = linkStore.link()
                val deleting = linkStore.deletionPending.first()
                val deletedMessage = linkStore.pendingDeletedMessage()
                status.state.value =
                    if (deleting) {
                        AccountState.Deleting()
                    } else {
                        link?.let { AccountState.SignedIn(it.username) } ?: AccountState.SignedOut
                    }
                deletedMessage?.let(status::post)
            }
        }

        /** The link and a pending removal of local data, read in one step. */
        suspend fun syncAccount(): SyncAccount = sync.account()

        /** A token of [accountId] without showing anything. Ends the session when only a new sign-in gives one. */
        suspend fun silentToken(
            accountId: String,
            forceRefresh: Boolean = false,
        ): SilentToken = sync.token(accountId, forceRefresh)

        /** The Denz API refused a renewed token of [accountId]. */
        suspend fun sessionRefused(accountId: String) = sync.ended(accountId)

        /** Opens the sign-in page. Ignored unless the device is signed out or the session has ended. */
        fun signIn(activity: Activity) = signIns.signIn(activity)

        /** As [signIn], but without a new passcode when the last attempt got past it. */
        fun retry(activity: Activity) = signIns.retry(activity)

        fun messageHandled(id: Long) {
            val handled = status.message.value?.takeIf { it.id == id }
            status.messageHandled(id)
            if (handled?.kind !in deletionMessages) return
            scope.launch {
                try {
                    linkStore.deletedMessageShown()
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Exception) {
                    // Then it is shown once more at the next app start.
                }
            }
        }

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
                    syncScheduler.cancelAll()
                    if (removeData) {
                        // A removal that is still being repeated does not hold the sign-out back.
                        localDataWiper.wipe { linkStore.writeSignOut(it) }
                    } else {
                        linkStore.signOutKeepingData()
                    }
                    signingOut.set(false)
                    status.state.value = AccountState.SignedOut
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Exception) {
                    // Nothing was stored, so the user is still signed in.
                    syncScheduler.onSignedIn()
                    // Released before the failure shows, so that trying again is not ignored.
                    signingOut.set(false)
                    status.state.value = current
                    status.post(AccountState.MessageKind.SignOutFailed)
                }
                status.authMutex.withLock {
                    // A sign-in can get here first; its account still waits for a choice.
                    if (!signIns.hasUnlinkedAccount) session.removeUnlinked()
                }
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
