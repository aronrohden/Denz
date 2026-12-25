package dk.rohden.denz.account.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import dk.rohden.denz.auth.data.AccountLinkStore
import dk.rohden.denz.auth.data.AccountRepository
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.sync.data.SyncScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import javax.inject.Inject

/**
 * The backend refused the linked account as gone, so it was deleted elsewhere: the device stops syncing and signs
 * out, keeping its data. It is recorded as a confirmed deletion first, so the next start finishes what is interrupted.
 */
class AccountGoneHandler
    @Inject
    constructor(
        private val dataStore: DataStore<Preferences>,
        private val account: AccountRepository,
        private val syncScheduler: SyncScheduler,
        private val finisher: AccountLocalFinisher,
        private val queue: LocalUserWriteQueue,
        private val deletion: AccountDeletionRepository,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
        /** Finishes also when the caller is cancelled, as the sync run that asks is by this. Never throws. */
        suspend fun handle(accountId: String) {
            scope
                .async {
                    try {
                        if (!record(accountId)) return@async
                        account.deletion.deletionStarted()
                        syncScheduler.cancelAll()
                        queue.submit { finisher.finish() }
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (_: Exception) {
                        // Not recorded: the next sync is refused again. Recorded: the queued work finishes it.
                    }
                    deletion.resume()
                }.await()
        }

        // Not while this device deletes the account itself, which decides what happens to its data.
        private suspend fun record(accountId: String): Boolean {
            var recorded = false
            dataStore.edit {
                recorded =
                    it[AccountLinkStore.PENDING_DELETION_KEY] == null &&
                    it[AccountLinkStore.ACCOUNT_ID_KEY] == accountId
                if (recorded) {
                    it[AccountLinkStore.PENDING_DELETION_KEY] = AccountLinkStore.DELETED_ELSEWHERE
                    it[PENDING_DELETION_STAGE_KEY] = LOCAL_STAGE
                }
            }
            return recorded
        }
    }
