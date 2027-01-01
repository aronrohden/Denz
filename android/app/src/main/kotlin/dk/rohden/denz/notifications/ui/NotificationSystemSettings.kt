package dk.rohden.denz.notifications.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import dk.rohden.denz.notifications.NotificationCategory

fun openAppNotificationSettings(context: Context) {
    open(context, appIntent(context, Settings.ACTION_APP_NOTIFICATION_SETTINGS))
}

fun openChannelSettings(
    context: Context,
    category: NotificationCategory,
) {
    open(
        context,
        appIntent(context, Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_CHANNEL_ID, category.channelId),
    )
}

/** Where Live Updates are turned on, or Denz's notification settings on a device without that screen. */
fun openLiveUpdateSettings(context: Context) {
    val opened =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA &&
            open(context, appIntent(context, Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS))
    if (!opened) openAppNotificationSettings(context)
}

private fun appIntent(
    context: Context,
    action: String,
) = Intent(action).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)

private fun open(
    context: Context,
    intent: Intent,
): Boolean =
    try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
