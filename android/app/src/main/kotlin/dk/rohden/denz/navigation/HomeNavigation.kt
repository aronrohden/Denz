package dk.rohden.denz.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.compose.navigation
import dk.rohden.denz.home.ui.HomeViewModel
import dk.rohden.denz.home.ui.HomeRoute as HomeScreenRoute

internal fun NavGraphBuilder.home(
    navController: NavHostController,
    homeViewModelProvider: @Composable () -> HomeViewModel,
) {
    navigation<HomeGraph>(startDestination = HomeRoute) {
        composable<HomeRoute> {
            HomeScreenRoute(
                viewModel = homeViewModelProvider(),
                onOpenWorkout = navController::openWorkout,
                onOpenLog = { navController.navigate(LogDetailRoute(it)) { launchSingleTop = true } },
            )
        }
    }
}
