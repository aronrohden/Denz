package dk.rohden.denz.notifications

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/** A clock that Android counts on its own, from [at] or down to it. */
data class NotificationChronometer(
    val at: Instant,
    val countsDown: Boolean,
)

/** What a notification says. The poster adds its channel, id and lock-screen privacy. */
class NotificationDraft internal constructor(
    category: NotificationCategory,
) {
    var title: CharSequence? = null
    var text: CharSequence? = null

    /** All a locked screen shows. A string resource, so that it can hold no name or value. */
    @StringRes
    var publicVersion: Int? = category.publicVersion

    /** From [DenzPendingIntents]. */
    var contentIntent: PendingIntent? = null

    /** Shown on a locked screen too. */
    var chronometer: NotificationChronometer? = null

    internal var configuration: NotificationCompat.Builder.() -> Unit = {}
        private set

    /** For what else the notification has. The channel and the privacy cannot be changed here. */
    fun configure(block: NotificationCompat.Builder.() -> Unit) {
        configuration = block
    }
}

/** The one way to show a notification. */
@Singleton
class NotificationPoster
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val prefs: NotificationPrefs,
        private val gate: NotificationGate,
        private val channels: NotificationChannels,
        @IoDispatcher dispatcher: CoroutineDispatcher,
    ) {
        // One at a time, so that posts and removals keep their order.
        private val lane = dispatcher.limitedParallelism(1)

        /** False when the category may not post now, or the draft has no public version. */
        suspend fun post(
            category: NotificationCategory,
            build: NotificationDraft.() -> Unit,
        ): Boolean =
            withContext(lane) {
                channels.ensure()
                if (!mayPost(category)) return@withContext false
                val draft = NotificationDraft(category).apply(build)
                val publicVersion = draft.publicVersion ?: return@withContext false
                try {
                    NotificationManagerCompat
                        .from(context)
                        .notify(category.notificationId, notification(category, draft, publicVersion))
                    true
                } catch (_: SecurityException) {
                    // The permission was taken away after it was checked.
                    false
                }
            }

        suspend fun cancel(category: NotificationCategory) =
            withContext(lane) {
                NotificationManagerCompat.from(context).cancel(category.notificationId)
            }

        suspend fun isShown(category: NotificationCategory): Boolean =
            withContext(lane) {
                NotificationManagerCompat.from(context).activeNotifications.any { it.id == category.notificationId }
            }

        /** Removes what is shown of a category as it is turned off. Never returns. */
        internal suspend fun cancelWhenTurnedOff() {
            prefs
                .observe()
                .map { settings -> NotificationCategory.entries.filterNot(settings::isOn) }
                .distinctUntilChanged()
                .collect { off -> off.forEach { cancel(it) } }
        }

        private suspend fun mayPost(category: NotificationCategory): Boolean =
            prefs.observe().first().isOn(category) && gate.permitted() && gate.channelOn(category)

        private fun notification(
            category: NotificationCategory,
            draft: NotificationDraft,
            @StringRes publicVersion: Int,
        ): Notification =
            builder(category)
                .apply(draft.configuration)
                .count(draft.chronometer)
                .setContentTitle(draft.title)
                .setContentText(draft.text)
                .setContentIntent(draft.contentIntent)
                .setChannelId(category.channelId)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(
                    builder(category)
                        .setContentTitle(context.getString(publicVersion))
                        .setContentIntent(draft.contentIntent)
                        .count(draft.chronometer)
                        .build(),
                ).build()

        private fun NotificationCompat.Builder.count(
            chronometer: NotificationChronometer?,
        ): NotificationCompat.Builder =
            chronometer?.let {
                setWhen(it.at.toEpochMilli())
                    .setShowWhen(true)
                    .setUsesChronometer(true)
                    .setChronometerCountDown(it.countsDown)
            } ?: this

        private fun builder(category: NotificationCategory) =
            NotificationCompat
                .Builder(context, category.channelId)
                .setSmallIcon(DenzIcons.ExerciseRepsWeight.drawable)
    }
