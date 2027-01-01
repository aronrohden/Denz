package dk.rohden.denz.notifications.reminders

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/** Looks at the reminders when one can be due and no process may be running. */
@HiltWorker
class ReminderWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted parameters: WorkerParameters,
        private val scheduler: ReminderScheduler,
    ) : CoroutineWorker(context, parameters) {
        override suspend fun doWork(): Result {
            scheduler.run()
            return Result.success()
        }
    }
