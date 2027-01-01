package dk.rohden.denz.notifications

import android.app.NotificationManager
import androidx.annotation.StringRes
import dk.rohden.denz.R

/**
 * The categories, each its own Android channel, in the order they are listed. Changing an importance needs a new
 * channel id. [publicVersion] is the fixed text of a locked screen, which body metrics gives with each notification.
 */
enum class NotificationCategory(
    val channelId: String,
    val notificationId: Int,
    val importance: Int,
    val onByDefault: Boolean,
    @StringRes val title: Int,
    @StringRes val description: Int,
    @StringRes val publicVersion: Int?,
) {
    WORKOUT_REMINDERS(
        "workout_reminders",
        NotificationIds.WORKOUT_REMINDERS,
        NotificationManager.IMPORTANCE_DEFAULT,
        true,
        R.string.notification_category_workout_reminders,
        R.string.notification_category_workout_reminders_description,
        R.string.notification_public_workout_reminder,
    ),
    PINNED_SESSION(
        "pinned_session",
        NotificationIds.PINNED_SESSION,
        NotificationManager.IMPORTANCE_LOW,
        true,
        R.string.notification_category_pinned_session,
        R.string.notification_category_pinned_session_description,
        R.string.notification_public_workout_in_progress,
    ),
    PIN_BEFORE_START(
        "pin_before_start",
        NotificationIds.PIN_BEFORE_START,
        NotificationManager.IMPORTANCE_LOW,
        false,
        R.string.notification_category_pin_before_start,
        R.string.notification_category_pin_before_start_description,
        R.string.notification_public_next_workout,
    ),
    COOLDOWN_FINISHED(
        "cooldown_finished",
        NotificationIds.COOLDOWN_FINISHED,
        NotificationManager.IMPORTANCE_HIGH,
        true,
        R.string.notification_category_cooldown_finished,
        R.string.notification_category_cooldown_finished_description,
        R.string.notification_public_rest_over,
    ),
    MISSED_SESSIONS(
        "missed_sessions",
        NotificationIds.MISSED_SESSIONS,
        NotificationManager.IMPORTANCE_DEFAULT,
        false,
        R.string.notification_category_missed_sessions,
        R.string.notification_category_missed_sessions_description,
        R.string.notification_public_missed_session,
    ),
    BODY_METRICS(
        "body_metrics",
        NotificationIds.BODY_METRICS,
        NotificationManager.IMPORTANCE_DEFAULT,
        false,
        R.string.notification_category_body_metrics,
        R.string.notification_category_body_metrics_description,
        null,
    ),
}
