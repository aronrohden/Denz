package dk.rohden.denz.navigation

import android.content.Intent
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.notifications.DenzPendingIntents
import dk.rohden.denz.notifications.NotificationRoutes
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val ID = "0f8fad5b-d9cb-469f-a165-70867728950e"

@RunWith(RobolectricTestRunner::class)
class NotificationRouteParserTest {
    private fun tap(route: String) = Intent().putExtra(DenzPendingIntents.EXTRA_ROUTE, route)

    @Test
    fun aWorkoutRouteOpensThatWorkout() {
        assertThat(NotificationRouteParser.parse(tap(NotificationRoutes.workout(ID)))).isEqualTo(WorkoutRoute(ID))
    }

    @Test
    fun anythingElseOpensNothing() {
        listOf("", "workout/", "workout/resting", "workout/$ID/extra", "workout/$ID ", "log/$ID", ID).forEach {
            assertThat(NotificationRouteParser.parse(tap(it)), it).isNull()
        }
        assertThat(NotificationRouteParser.parse(Intent())).isNull()
        assertThat(NotificationRouteParser.parse(Intent().putExtra(DenzPendingIntents.EXTRA_ROUTE, 1))).isNull()
    }

    @Test
    fun aTapReplayedFromTheRecentAppsOpensNothing() {
        val replayed = tap(NotificationRoutes.workout(ID)).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)

        assertThat(NotificationRouteParser.parse(replayed)).isNull()
    }
}
