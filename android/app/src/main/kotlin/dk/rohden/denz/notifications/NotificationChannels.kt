package dk.rohden.denz.notifications

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NotificationChannels
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        /** Creates what is missing; what the user set on a channel stays. Call off the main thread. */
        fun ensure() {
            context
                .getSystemService(NotificationManager::class.java)
                .createNotificationChannels(NotificationCategory.entries.map(::channel))
        }

        private fun channel(category: NotificationCategory) =
            NotificationChannel(category.channelId, context.getString(category.title), category.importance).apply {
                description = context.getString(category.description)
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                if (category == NotificationCategory.PINNED_SESSION) setSound(null, null)
                if (category == NotificationCategory.COOLDOWN_FINISHED) {
                    setSound(null, null)
                    enableVibration(true)
                }
            }
    }
