package dk.rohden.denz.account.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dk.rohden.denz.auth.data.AccountLinkStore
import dk.rohden.denz.auth.data.AccountRepository
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.data.api.model.AccountDeletionRequest
import dk.rohden.denz.data.user.LocalUserWriteQueue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import retrofit2.HttpException

/** On the output of a failed run: what the deletion waits for. */
internal const val WAITING_FOR_KEY = "waiting_for"

private const val CONFIRMATION = "delete-my-account"
private const val COMPLETED = "completed"
private const val BAD_REQUEST = 400
private const val UNAUTHORIZED = 401
private const val FORBIDDEN = 403

/**
 * Carries out a started deletion: first in the cloud, then on the device. A retry waits for the network and its
 * backoff; a failure waits for the user.
 */
@HiltWorker
class AccountDeletionWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted parameters: WorkerParameters,
        private val dataStore: DataStore<Preferences>,
        private val linkStore: AccountLinkStore,
        private val account: AccountRepository,
        private val apis: AccountDeletionApiFactory,
        private val finisher: AccountLocalFinisher,
        private val queue: LocalUserWriteQueue,
    ) : CoroutineWorker(context, parameters) {
        override suspend fun doWork(): Result =
            try {
                when (dataStore.data.first()[PENDING_DELETION_STAGE_KEY]) {
                    CLOUD_STAGE -> deleteInCloud()
                    LOCAL_STAGE -> finishOnDevice()
                    else -> Result.success()
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                // No network, a timeout, or storage that may work later.
                Result.retry()
            }

        private suspend fun deleteInCloud(): Result {
            // Without a link there is no account to delete from here.
            val accountId = linkStore.linkOrThrow()?.accountId ?: return finishOnDevice()
            return when (account.silentToken(accountId)) {
                AccountRepository.SilentToken.NeedsSignIn -> waitFor(AccountState.WaitingFor.SignIn)
                is AccountRepository.SilentToken.Granted -> requestDeletion(accountId)
                else -> Result.retry()
            }
        }

        private suspend fun requestDeletion(accountId: String): Result =
            try {
                val response = apis.create(accountId).deleteAccount(AccountDeletionRequest(CONFIRMATION))
                if (response.status == COMPLETED) {
                    dataStore.edit { it[PENDING_DELETION_STAGE_KEY] = LOCAL_STAGE }
                    finishOnDevice()
                } else {
                    // Data is left, so the call is repeated.
                    Result.retry()
                }
            } catch (refusal: HttpException) {
                when (refusal.code()) {
                    UNAUTHORIZED -> waitFor(AccountState.WaitingFor.SignIn)
                    BAD_REQUEST, FORBIDDEN -> waitFor(AccountState.WaitingFor.Error)
                    else -> Result.retry()
                }
            }

        private suspend fun finishOnDevice(): Result {
            queue.submit { finisher.finish() }
            return Result.success()
        }

        private fun waitFor(waitingFor: AccountState.WaitingFor): Result =
            Result.failure(workDataOf(WAITING_FOR_KEY to waitingFor.name))
    }
