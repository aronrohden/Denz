package dk.rohden.denz.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.compose.navigation
import dk.rohden.denz.calendar.ui.SessionPreviewViewModel
import dk.rohden.denz.home.ui.HomeViewModel
import dk.rohden.denz.progress.ui.ProgressRoute
import dk.rohden.denz.progress.ui.ProgressViewModel
import dk.rohden.denz.home.ui.HomeRoute as HomeScreenRoute

internal fun NavGraphBuilder.home(
    navController: NavHostController,
    providers: HomeProviders,
    sessionPreviewViewModelProvider: @Composable (NavBackStackEntry) -> SessionPreviewViewModel,
    muscleGroups: NavGraphBuilder.() -> Unit,
    onGoToPrograms: () -> Unit,
) {
    navigation<HomeGraph>(startDestination = HomeRoute) {
        composable<HomeRoute> {
            val openMuscleGroup: (String) -> Unit = {
                navController.navigate(MuscleGroupEditorRoute(it)) { launchSingleTop = true }
            }
            HomeScreenRoute(
                viewModel = providers.current(),
                onOpenWorkout = navController::openWorkout,
                onOpenLog = { navController.navigate(LogDetailRoute(it)) { launchSingleTop = true } },
                onOpenPreview = navController::openSessionPreview,
                onGoToPrograms = onGoToPrograms,
                onOpenMuscleGroup = openMuscleGroup,
                progressContent = { ProgressRoute(providers.progress(), it, openMuscleGroup) },
            )
        }
        sessionPreviewRoute(navController, sessionPreviewViewModelProvider)
        muscleGroups()
    }
}
