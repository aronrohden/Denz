package dk.rohden.denz.navigation

import android.content.Intent
import dk.rohden.denz.notifications.DenzPendingIntents
import dk.rohden.denz.notifications.NotificationRoutes

private val uuid = Regex("""[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}""")

/** The screen a tapped notification asks for. The launcher activity is exported, so nothing of the extra is trusted. */
object NotificationRouteParser {
    fun parse(intent: Intent): Any? {
        // Replayed from the recent apps, the tap is long over.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
        // Another app's extras may not even be readable.
        return parse(runCatching { intent.getStringExtra(DenzPendingIntents.EXTRA_ROUTE) }.getOrNull())
    }

    fun parse(route: String?): Any? =
        route
            ?.takeIf { it.startsWith(NotificationRoutes.WORKOUT_PREFIX) }
            ?.removePrefix(NotificationRoutes.WORKOUT_PREFIX)
            ?.takeIf(uuid::matches)
            ?.let(::WorkoutRoute)
}
