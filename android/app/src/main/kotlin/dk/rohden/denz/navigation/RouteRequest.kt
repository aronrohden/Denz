package dk.rohden.denz.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavHostController

/** A screen to show, such as a tapped notification asks for; [opened] is told once it is. */
class RouteRequest(
    val route: Any,
    val opened: () -> Unit,
)

/** Compose it after the NavHost, which only then has its graph. */
@Composable
internal fun OpenRequestedRoute(
    navController: NavHostController,
    request: RouteRequest?,
) {
    LaunchedEffect(request?.route) {
        if (request != null) {
            navController.navigate(request.route) { launchSingleTop = true }
            request.opened()
        }
    }
}
