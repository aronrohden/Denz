package dk.rohden.denz.notifications.pinned

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.notifications.NotificationRoutes
import dk.rohden.denz.notifications.reminders.ReminderLedgerStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

private const val HANDLE_MILLIS = 8_000L

/** Receives the delete intents of the pinned card and of the pin before start. */
@AndroidEntryPoint
class PinnedDismissReceiver : BroadcastReceiver() {
    @Inject
    lateinit var dismissal: PinnedDismissal

    @Inject
    lateinit var ledgers: ReminderLedgerStore

    @Inject
    @ApplicationScope
    lateinit var scope: CoroutineScope

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val workoutId = intent.getStringExtra(EXTRA_WORKOUT_ID)?.takeIf(uuid::matches)
        val pinKey = intent.getStringExtra(EXTRA_PIN_KEY)?.takeIf { NotificationRoutes.occurrenceOf(it) != null }
        val pinDay = intent.getLongExtra(EXTRA_PIN_DAY, Long.MIN_VALUE)
        if (workoutId == null && pinKey == null) return
        val pending: PendingResult? = goAsync()
        scope.launch {
            try {
                withTimeoutOrNull(HANDLE_MILLIS) {
                    workoutId?.let { dismissal.dismiss(it) }
                    pinKey?.let { key -> ledgers.update { it.pinDismissed(pinDay, key) } }
                }
            } finally {
                pending?.finish()
            }
        }
    }

    companion object {
        const val EXTRA_WORKOUT_ID = "dk.rohden.denz.extra.WORKOUT_ID"
        const val EXTRA_PIN_KEY = "dk.rohden.denz.extra.PIN_KEY"
        const val EXTRA_PIN_DAY = "dk.rohden.denz.extra.PIN_DAY"
    }
}
