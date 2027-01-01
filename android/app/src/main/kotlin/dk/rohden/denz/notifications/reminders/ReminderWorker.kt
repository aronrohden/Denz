package dk.rohden.denz.notifications.reminders

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException

/** Looks at the reminders when one can be due and no process may be running. */
@HiltWorker
class ReminderWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted parameters: WorkerParameters,
        private val scheduler: ReminderScheduler,
    ) : CoroutineWorker(context, parameters) {
        // A failure that ended the work would end the chain of wake-ups with it.
        override suspend fun doWork(): Result =
            try {
                scheduler.run()
                Result.success()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                // Not logged: notification content never reaches the log.
                Result.retry()
            }
    }
