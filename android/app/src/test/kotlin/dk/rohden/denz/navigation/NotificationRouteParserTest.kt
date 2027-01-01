package dk.rohden.denz.navigation

import android.content.Intent
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.SlotKey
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
    fun aSessionRouteOpensThatSessionsPreview() {
        val route = NotificationRoutes.session(OccurrenceKey(ID, SlotKey(ID, 2, ID), ID))

        assertThat(NotificationRouteParser.parse(tap(route))).isEqualTo(SessionPreviewDestination(ID, ID, 2, ID, ID))
    }

    @Test
    fun aCalendarRouteOpensTheCalendarOnToday() {
        listOf(NotificationRoutes.CALENDAR_TODAY, NotificationRoutes.missed(ID)).forEach {
            assertThat(NotificationRouteParser.parse(tap(it)), it).isEqualTo(CalendarTodayRequest)
        }
    }

    @Test
    fun aMalformedSessionOrCalendarRouteOpensOnlyTheCalendar() {
        listOf(
            "session/",
            "session/$ID",
            "session/$ID/$ID/-1/$ID/$ID",
            "session/$ID/$ID/10000/$ID/$ID",
            "session/$ID/$ID/x/$ID/$ID",
            "session/$ID/$ID/0/$ID/push",
            "session/$ID/$ID/0/$ID/$ID/extra",
            "calendar/../log",
        ).forEach {
            assertThat(NotificationRouteParser.parse(tap(it)), it).isEqualTo(CalendarTodayRequest)
        }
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
