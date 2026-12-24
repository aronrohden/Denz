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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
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

/** Puts sync work into WorkManager, which is only initialised by the first call. */
@Singleton
class SyncScheduler
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        private val workManager get() = WorkManager.getInstance(context)

        /** A sync at once, and one in the background from time to time. Only while an account is linked. */
        fun onSignedIn() {
            syncNow()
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
            workManager.enqueueUniquePeriodicWork(PERIODIC_SYNC_WORK, ExistingPeriodicWorkPolicy.KEEP, periodic)
        }

        /** Runs as soon as there is a network, after a sync that is already queued or running. */
        fun syncNow() {
            workManager.enqueueUniqueWork(SYNC_WORK, ExistingWorkPolicy.APPEND_OR_REPLACE, oneTimeSync().build())
        }

        /** Runs at once: behind a run that is waiting out its backoff, a new one would have to wait too. */
        fun retryNow() {
            workManager.enqueueUniqueWork(SYNC_WORK, ExistingWorkPolicy.REPLACE, oneTimeSync().build())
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
            workManager.cancelAllWorkByTag(SYNC_TAG).await()
        }
    }
