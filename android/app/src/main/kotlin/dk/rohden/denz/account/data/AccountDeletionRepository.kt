package dk.rohden.denz.account.data

import android.app.Activity
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.await
import dagger.hilt.android.qualifiers.ApplicationContext
import dk.rohden.denz.auth.data.AccountDeletionAccess
import dk.rohden.denz.auth.data.AccountLinkStore
import dk.rohden.denz.auth.data.AccountRepository
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.data.network.NetworkMonitor
import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.sync.data.SyncScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/** What happens to the data on this device once the account is deleted. */
enum class LocalDataChoice(
    internal val stored: String,
) {
    Keep("keep"),
    Remove("remove"),
}

internal const val ACCOUNT_DELETION_WORK = "account-deletion"
internal val PENDING_DELETION_STAGE_KEY = stringPreferencesKey("pending_account_deletion_stage")

/** The cloud has not confirmed the deletion yet. */
internal const val CLOUD_STAGE = "cloud"

/** The cloud has confirmed it; the device is what is left. */
internal const val LOCAL_STAGE = "local"

private val InitialBackoff = Duration.ofSeconds(30)

/** Starts the deletion of the linked account and keeps it going. There is no way back from it. */
@Singleton
class AccountDeletionRepository
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val dataStore: DataStore<Preferences>,
        private val account: AccountRepository,
        private val syncScheduler: SyncScheduler,
        private val networkMonitor: NetworkMonitor,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
        private val following = AtomicBoolean()
        private val signingIn = AtomicBoolean()

        /**
         * Records the deletion, from which on nothing syncs, and hands it to the background work. Finishes also when
         * the caller is gone. Starts nothing when [accountId] is no longer linked or a deletion is pending. Throws,
         * with nothing started, when it cannot be recorded.
         */
        suspend fun start(
            choice: LocalDataChoice,
            accountId: String,
        ) {
            scope
                .async {
                    var started = false
                    // Checked in the write, as a sign-out or a refusal as gone may have come during the sign-in.
                    dataStore.edit {
                        started =
                            it[AccountLinkStore.PENDING_DELETION_KEY] == null &&
                            it[AccountLinkStore.ACCOUNT_ID_KEY] == accountId
                        if (started) {
                            it[AccountLinkStore.PENDING_DELETION_KEY] = choice.stored
                            it[PENDING_DELETION_STAGE_KEY] = CLOUD_STAGE
                        }
                    }
                    if (!started) return@async
                    account.deletion.deletionStarted()
                    bestEffort { syncScheduler.cancelAll() }
                    queueWork()
                }.await()
        }

        /** Signs in again to the account being deleted and then carries on. */
        fun signInToContinue(activity: Activity) {
            if (!signingIn.compareAndSet(false, true)) return
            scope.launch {
                try {
                    if (!networkMonitor.isOnline()) {
                        account.deletion.post(AccountState.MessageKind.DeletionOffline)
                        return@launch
                    }
                    when (account.deletion.reauthenticate(activity)) {
                        is AccountDeletionAccess.Outcome.Confirmed -> {
                            queueWork()
                        }

                        AccountDeletionAccess.Outcome.Cancelled -> {}

                        AccountDeletionAccess.Outcome.DifferentAccount -> {
                            account.deletion.post(AccountState.MessageKind.DeletionDifferentAccount)
                        }

                        AccountDeletionAccess.Outcome.Failed -> {
                            account.deletion.post(AccountState.MessageKind.DeletionFailed)
                        }
                    }
                } finally {
                    signingIn.set(false)
                }
            }
        }

        fun tryAgain() {
            scope.launch { queueWork() }
        }

        /** Queues the work of a deletion that is still pending, without waiting for it. */
        internal fun resume() {
            scope.launch {
                bestEffort {
                    if (dataStore.data.first()[AccountLinkStore.PENDING_DELETION_KEY] != null) queueWork()
                }
            }
        }

        // Queued work that exists is kept; a finished one, as after a failure, is replaced.
        private suspend fun queueWork() {
            // The deletion is recorded, so it has started also when its work cannot be queued now.
            bestEffort { enqueue() }
            followWork()
        }

        private suspend fun enqueue() {
            val request =
                OneTimeWorkRequestBuilder<AccountDeletionWorker>()
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, InitialBackoff)
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .build()
            WorkManager
                .getInstance(context)
                .enqueueUniqueWork(ACCOUNT_DELETION_WORK, ExistingWorkPolicy.KEEP, request)
                .await()
        }

        /** Keeps the account state up to date with what the queued work waits for. */
        private fun followWork() {
            if (!following.compareAndSet(false, true)) return
            scope.launch {
                try {
                    account.state.first { it != AccountState.Loading }
                    bestEffort {
                        WorkManager
                            .getInstance(context)
                            .getWorkInfosForUniqueWorkFlow(ACCOUNT_DELETION_WORK)
                            .collect { work -> account.deletion.waitingFor(waitingFor(work.firstOrNull())) }
                    }
                } finally {
                    following.set(false)
                }
            }
        }

        private fun waitingFor(work: WorkInfo?): AccountState.WaitingFor =
            when (work?.state) {
                // Queued again after a run, or held back by the missing network.
                WorkInfo.State.ENQUEUED -> {
                    if (work.runAttemptCount > 0 || !networkMonitor.isOnline()) {
                        AccountState.WaitingFor.Connection
                    } else {
                        AccountState.WaitingFor.None
                    }
                }

                WorkInfo.State.FAILED -> {
                    work.outputData
                        .getString(WAITING_FOR_KEY)
                        ?.let(AccountState.WaitingFor::valueOf)
                        ?: AccountState.WaitingFor.Error
                }

                else -> {
                    AccountState.WaitingFor.None
                }
            }

        private suspend fun bestEffort(block: suspend () -> Unit) {
            try {
                block()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                // A later app start or a new try does it again.
            }
        }
    }
