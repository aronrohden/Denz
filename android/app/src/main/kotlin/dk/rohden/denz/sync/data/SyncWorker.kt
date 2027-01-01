package dk.rohden.denz.sync.data

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException

@HiltWorker
class SyncWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted parameters: WorkerParameters,
        private val engine: SyncEngine,
        private val scheduler: SyncScheduler,
        private val afterSync: AfterSync,
    ) : CoroutineWorker(context, parameters) {
        override suspend fun doWork(): Result {
            val outcome = engine.run()
            // Also after a run that did not finish, which can have applied some changes.
            lookAgain()
            return when (outcome) {
                SyncOutcome.SUCCESS -> {
                    Result.success()
                }

                SyncOutcome.RETRY -> {
                    Result.retry()
                }

                SyncOutcome.FAILURE -> {
                    Result.failure()
                }

                SyncOutcome.CONTINUE -> {
                    scheduler.syncNow()
                    Result.success()
                }
            }
        }

        private suspend fun lookAgain() {
            try {
                afterSync.run()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                // The sync itself is done. Not logged: sync must not log.
                return
            }
        }
    }
