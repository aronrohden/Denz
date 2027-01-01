package dk.rohden.denz.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavHostController

/** A screen to show, such as a tapped notification asks for; [opened] is told once it is. */
class RouteRequest(
    val route: Any,
    val opened: () -> Unit,
)

/** Plan > Calendar on today, where the missed-sessions prompts are too. */
data object CalendarTodayRequest

/** Compose it after the NavHost, which only then has its graph. */
@Composable
internal fun OpenRequestedRoute(
    navController: NavHostController,
    request: RouteRequest?,
) {
    LaunchedEffect(request?.route) {
        if (request != null) {
            when (val route = request.route) {
                CalendarTodayRequest -> {
                    navController.openCalendar()
                }

                // Over the calendar, where a preview of a session that is gone closes to.
                is SessionPreviewDestination -> {
                    navController.openCalendar()
                    navController.navigate(route) { launchSingleTop = true }
                }

                else -> {
                    navController.navigate(route) { launchSingleTop = true }
                }
            }
            request.opened()
        }
    }
}

/** A Plan screen of its own, which opens on the calendar and today whatever was last looked at. */
private fun NavHostController.openCalendar() {
    popBackStack<HomeRoute>(inclusive = false)
    navigate(PlanGraph)
}
