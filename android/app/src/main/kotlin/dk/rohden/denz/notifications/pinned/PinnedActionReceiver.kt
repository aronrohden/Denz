package dk.rohden.denz.notifications.pinned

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

/** Receives the buttons of the pinned card. */
@AndroidEntryPoint
class PinnedActionReceiver : BroadcastReceiver() {
    @Inject
    lateinit var handler: PinnedActionHandler

    @Inject
    @ApplicationScope
    lateinit var scope: CoroutineScope

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val request = PinnedActionRequest.from(intent) ?: return
        val pending: PendingResult? = goAsync()
        scope.launch {
            try {
                withTimeoutOrNull(HANDLE_MILLIS) { handler.handle(request) }
            } finally {
                pending?.finish()
            }
        }
    }
}
