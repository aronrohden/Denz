package dk.rohden.denz.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.compose.navigation
import dk.rohden.denz.home.ui.HomeViewModel
import dk.rohden.denz.home.ui.WorkoutEntryRoute
import dk.rohden.denz.home.ui.WorkoutEntryViewModel
import dk.rohden.denz.home.ui.HomeRoute as HomeScreenRoute

/** Without a provider for the workout entry, Home shows none. */
internal fun NavGraphBuilder.home(
    navController: NavHostController,
    homeViewModelProvider: @Composable () -> HomeViewModel,
    workoutEntryViewModelProvider: (@Composable () -> WorkoutEntryViewModel)?,
) {
    navigation<HomeGraph>(startDestination = HomeRoute) {
        composable<HomeRoute> {
            val workoutEntry = workoutEntryViewModelProvider?.invoke()
            HomeScreenRoute(
                viewModel = homeViewModelProvider(),
                onOpenWorkout = navController::openWorkout,
                workoutEntry =
                    workoutEntry?.let {
                        {
                            WorkoutEntryRoute(
                                viewModel = it,
                                onOpenWorkout = navController::openWorkout,
                                onOpenLog = { id -> navController.navigate(LogDetailRoute(id)) },
                            )
                        }
                    },
            )
        }
    }
}
