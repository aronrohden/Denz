package dk.rohden.denz.sync.data

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

@HiltWorker
class SyncWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted parameters: WorkerParameters,
        private val engine: SyncEngine,
        private val scheduler: SyncScheduler,
    ) : CoroutineWorker(context, parameters) {
        override suspend fun doWork(): Result =
            when (engine.run()) {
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
