package dk.rohden.denz.sync.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.await
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import javax.inject.Inject
import javax.inject.Singleton

internal const val SYNC_WORK = "sync"
internal const val PERIODIC_SYNC_WORK = "sync-periodic"
internal const val HELD_SYNC_WORK = "sync-held"

/** On every piece of sync work. */
internal const val SYNC_TAG = "sync"

private val InitialBackoff = Duration.ofSeconds(30)
private val PeriodicInterval = Duration.ofHours(6)
private val PeriodicFlex = Duration.ofHours(1)

/**
 * Puts sync work into WorkManager, which is only initialised by the first call. Asking for a sync never fails the
 * caller: what WorkManager cannot store, as with full storage, is asked for again by a later change or app start.
 */
@Singleton
class SyncScheduler
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        private val workManager get() = WorkManager.getInstance(context)

        // A request is decided by what is queued, which nothing else may change in between.
        private val queueing = Mutex()

        /** A sync at once, and one in the background from time to time. Only while an account is linked. */
        suspend fun onSignedIn() {
            val periodic =
                PeriodicWorkRequestBuilder<SyncWorker>(PeriodicInterval, PeriodicFlex)
                    .setConstraints(
                        Constraints
                            .Builder()
                            .setRequiredNetworkType(NetworkType.CONNECTED)
                            .setRequiresBatteryNotLow(true)
                            .build(),
                    ).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, InitialBackoff)
                    .addTag(SYNC_TAG)
                    .build()
            // Under one lock, so a cancellation cannot fall between the two. The periodic one first: whoever sees the
            // sync queued finds this one too.
            queueing.withLock {
                bestEffort {
                    workManager
                        .enqueueUniquePeriodicWork(PERIODIC_SYNC_WORK, ExistingPeriodicWorkPolicy.KEEP, periodic)
                        .await()
                }
                bestEffort { queueSync() }
            }
        }

        /**
         * Runs as soon as there is a network. A running sync gets one more run behind it, unless one is queued. A sync
         * that only waits, for its backoff or for the network, is replaced: behind it this one would have to wait too.
         */
        suspend fun syncNow() {
            queueing.withLock { bestEffort { queueSync() } }
        }

        /** Runs at once, also instead of a run that is queued or running. */
        suspend fun retryNow() {
            queueing.withLock { bestEffort { enqueue(ExistingWorkPolicy.REPLACE) } }
        }

        private suspend fun queueSync() {
            val unfinished =
                workManager.getWorkInfosForUniqueWorkFlow(SYNC_WORK).first().filterNot { it.state.isFinished }
            when {
                unfinished.none { it.state == WorkInfo.State.RUNNING } -> enqueue(ExistingWorkPolicy.REPLACE)
                unfinished.size == 1 -> enqueue(ExistingWorkPolicy.APPEND_OR_REPLACE)
            }
        }

        private suspend fun bestEffort(queue: suspend () -> Unit) {
            try {
                queue()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                // Not logged: sync packages log nothing.
            }
        }

        // Waits until it is stored, so that the next request sees it.
        private suspend fun enqueue(policy: ExistingWorkPolicy) {
            workManager.enqueueUniqueWork(SYNC_WORK, policy, oneTimeSync().build()).await()
        }

        /** Whether a sync is running now. */
        fun running(): Flow<Boolean> =
            flow {
                emitAll(
                    workManager
                        .getWorkInfosByTagFlow(SYNC_TAG)
                        .map { work -> work.any { it.state == WorkInfo.State.RUNNING } },
                )
            }

        /** A sync [delay] from now, for the deletions that are still held back. Replaces an earlier one. */
        fun syncAfter(delay: Duration) {
            workManager.enqueueUniqueWork(
                HELD_SYNC_WORK,
                ExistingWorkPolicy.REPLACE,
                oneTimeSync().setInitialDelay(delay).build(),
            )
        }

        private fun oneTimeSync() =
            OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, InitialBackoff)
                .addTag(SYNC_TAG)

        /** Also stops a sync that is running. */
        suspend fun cancelAll() {
            queueing.withLock { workManager.cancelAllWorkByTag(SYNC_TAG).await() }
        }
    }
