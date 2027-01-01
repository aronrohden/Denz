package dk.rohden.denz.notifications.pinned

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import dk.rohden.denz.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

private val uuid = Regex("""[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}""")

/** Receives the delete intent of the pinned card. */
@AndroidEntryPoint
class PinnedDismissReceiver : BroadcastReceiver() {
    @Inject
    lateinit var dismissal: PinnedDismissal

    @Inject
    @ApplicationScope
    lateinit var scope: CoroutineScope

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val workoutId = intent.getStringExtra(EXTRA_WORKOUT_ID)?.takeIf(uuid::matches) ?: return
        val pending: PendingResult? = goAsync()
        scope.launch {
            try {
                dismissal.dismiss(workoutId)
            } finally {
                pending?.finish()
            }
        }
    }

    companion object {
        const val EXTRA_WORKOUT_ID = "dk.rohden.denz.extra.WORKOUT_ID"
    }
}
