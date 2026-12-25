package dk.rohden.denz.account.data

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
import androidx.work.WorkManager
import androidx.work.await
import dagger.hilt.android.qualifiers.ApplicationContext
import dk.rohden.denz.auth.data.AccountLinkStore
import dk.rohden.denz.auth.data.AccountRepository
import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.sync.data.SyncScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import java.time.Duration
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
private const val CLOUD_STAGE = "cloud"
private val InitialBackoff = Duration.ofSeconds(30)

/** Starts the deletion of the linked account. There is no way back from it. */
@Singleton
class AccountDeletionRepository
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val dataStore: DataStore<Preferences>,
        private val account: AccountRepository,
        private val syncScheduler: SyncScheduler,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
        /**
         * Records the deletion, from which on nothing syncs, and hands it to the background work. Finishes also when
         * the caller is gone. Throws, with nothing started, when it cannot be recorded.
         */
        suspend fun start(choice: LocalDataChoice) {
            scope
                .async {
                    dataStore.edit {
                        it[AccountLinkStore.PENDING_DELETION_KEY] = choice.stored
                        it[PENDING_DELETION_STAGE_KEY] = CLOUD_STAGE
                    }
                    account.deletion.deletionStarted()
                    try {
                        syncScheduler.cancelAll()
                        enqueue()
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (_: Exception) {
                        // The deletion is recorded, so it has started; only its background work is missing.
                    }
                }.await()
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
    }
