package dk.rohden.denz.auth.data

import dk.rohden.denz.data.user.LocalDataWiper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.withLock

/** What sync may know about the account: which one it may work for, and a token of exactly that one. */
internal class AccountSync(
    private val status: AccountStatus,
    private val session: AccountSession,
    private val linkStore: AccountLinkStore,
) {
    suspend fun account(): AccountRepository.SyncAccount =
        try {
            linkStore.syncAccount()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            AccountRepository.SyncAccount.Unreadable
        }

    suspend fun token(
        accountId: String,
        forceRefresh: Boolean,
    ): AccountRepository.SilentToken {
        // Answered before the lock, which a sign-in page holds while it is open.
        if (hasEnded()) return AccountRepository.SilentToken.NeedsSignIn
        return try {
            if (linkStore.linkOrThrow()?.accountId != accountId) {
                AccountRepository.SilentToken.AccountChanged
            } else {
                status.authMutex.withLock { granted(accountId, forceRefresh) }
            }
        } catch (_: AuthException.UiRequired) {
            ended(accountId)
            AccountRepository.SilentToken.NeedsSignIn
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            AccountRepository.SilentToken.NetworkError
        }
    }

    private suspend fun granted(
        accountId: String,
        forceRefresh: Boolean,
    ): AccountRepository.SilentToken {
        // MSAL must hold the linked account, and answer with it.
        val result =
            session
                .takeIf { it.currentAccountId() == accountId }
                ?.acquireTokenSilent(forceRefresh)
                ?.takeIf { it.account.objectId == accountId }
                ?: throw AuthException.UiRequired()
        return AccountRepository.SilentToken.Granted(result.accessToken)
    }

    /** Only a new sign-in continues the session of [accountId], if that account is still linked. */
    suspend fun ended(accountId: String) {
        if (linkStore.link()?.accountId != accountId) return
        status.state.update { if (it is AccountState.SignedIn) AccountState.SignInAgain(it.username) else it }
    }

    private suspend fun hasEnded(): Boolean =
        status.state.first { it != AccountState.Loading } is AccountState.SignInAgain
}

// The link and the record of a pending removal from one read. Throws when the store cannot be read.
private suspend fun AccountLinkStore.syncAccount(): AccountRepository.SyncAccount {
    val preferences = dataStore.data.first()
    val link = preferences.linkOf(tenantId)
    return when {
        link == null -> AccountRepository.SyncAccount.SignedOut
        preferences[LocalDataWiper.REMOVAL_PENDING_KEY] == true -> AccountRepository.SyncAccount.RemovalPending
        else -> AccountRepository.SyncAccount.Linked(link.accountId)
    }
}
