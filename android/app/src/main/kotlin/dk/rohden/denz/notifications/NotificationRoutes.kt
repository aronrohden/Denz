package dk.rohden.denz.notifications

/** Where a tapped notification opens Denz, as given to [DenzPendingIntents.content]. */
object NotificationRoutes {
    const val WORKOUT_PREFIX = "workout/"

    fun workout(workoutId: String): String = "$WORKOUT_PREFIX$workoutId"
}
