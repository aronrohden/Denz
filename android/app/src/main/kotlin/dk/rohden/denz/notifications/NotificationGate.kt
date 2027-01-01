package dk.rohden.denz.notifications

import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.compose.runtime.Immutable
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import dagger.hilt.android.qualifiers.ApplicationContext
import dk.rohden.denz.di.IoDispatcher
import dk.rohden.denz.di.ProcessLifecycle
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/** What Android allows, as last read. */
@Immutable
data class NotificationSystemState(
    val permitted: Boolean,
    val channelsOff: Set<NotificationCategory>,
    val liveUpdatesOff: Boolean,
)

/** The one answer to whether a category may post: its setting, its channel and Denz's permission. */
@Singleton
class NotificationGate
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val prefs: NotificationPrefs,
        @ProcessLifecycle private val lifecycle: Lifecycle,
        @IoDispatcher private val dispatcher: CoroutineDispatcher,
    ) {
        private val refreshes = MutableStateFlow(0)

        /** Read again each time Denz comes to the front and after [refresh]. */
        val system: Flow<NotificationSystemState> =
            combine(
                lifecycle.currentStateFlow.map { it.isAtLeast(Lifecycle.State.STARTED) }.distinctUntilChanged(),
                refreshes,
            ) { _, _ -> read() }
                .distinctUntilChanged()
                .flowOn(dispatcher)

        fun observeEnabled(category: NotificationCategory): Flow<Boolean> =
            combine(prefs.observe(), system) { settings, state ->
                settings.isOn(category) && state.permitted && category !in state.channelsOff
            }.distinctUntilChanged()

        fun refresh() = refreshes.update { it + 1 }

        /** A call into the system, as are [channelOn] and [canPromote]: not for the main thread. */
        fun permitted(): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled()

        fun channelOn(category: NotificationCategory): Boolean =
            context
                .getSystemService(NotificationManager::class.java)
                .getNotificationChannel(category.channelId)
                ?.importance != NotificationManager.IMPORTANCE_NONE

        /** Whether Android shows a Live Update, which it does from Android 16 unless the user turned it off. */
        fun canPromote(): Boolean =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA &&
                NotificationManagerCompat.from(context).canPostPromotedNotifications()

        private fun read() =
            NotificationSystemState(
                permitted = permitted(),
                channelsOff = NotificationCategory.entries.filterNot(::channelOn).toSet(),
                liveUpdatesOff = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA && !canPromote(),
            )
    }
