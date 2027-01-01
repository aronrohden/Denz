package dk.rohden.denz.data.timer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import dk.rohden.denz.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

private const val HANDLE_MILLIS = 8_000L

/** Receives the alarm of [RestEndAlarm]. */
@AndroidEntryPoint
class RestEndReceiver : BroadcastReceiver() {
    @Inject
    lateinit var restEnd: RestEndHandler

    @Inject
    @ApplicationScope
    lateinit var scope: CoroutineScope

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val timerId = intent.getStringExtra(EXTRA_TIMER_ID) ?: return
        val pending: PendingResult? = goAsync()
        scope.launch {
            try {
                withTimeoutOrNull(HANDLE_MILLIS) { restEnd.handle(timerId) }
            } finally {
                pending?.finish()
            }
        }
    }

    companion object {
        const val EXTRA_TIMER_ID = "dk.rohden.denz.extra.TIMER_ID"
    }
}
