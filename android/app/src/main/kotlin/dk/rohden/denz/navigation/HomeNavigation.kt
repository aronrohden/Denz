package dk.rohden.denz.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.compose.navigation
import dk.rohden.denz.calendar.ui.SessionPreviewViewModel
import dk.rohden.denz.home.ui.HomeViewModel
import dk.rohden.denz.progress.ui.ProgressLink
import dk.rohden.denz.progress.ui.ProgressRoute
import dk.rohden.denz.progress.ui.ProgressViewModel
import dk.rohden.denz.progress.ui.TrendRoute
import dk.rohden.denz.home.ui.HomeRoute as HomeScreenRoute
import dk.rohden.denz.progress.ui.AllExercisesRoute as AllExercisesScreenRoute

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
                progressContent = {
                    ProgressRoute(
                        viewModel = providers.progress(),
                        contentPadding = it,
                        onOpenMuscleGroup = openMuscleGroup,
                        onOpenTrend = navController::openProgressLink,
                        onOpenAllExercises = { navController.navigate(AllExercisesRoute) { launchSingleTop = true } },
                    )
                },
            )
        }
        composable<TrendDestination> { entry ->
            TrendRoute(
                viewModel = providers.trends.trend(entry),
                onNavigateUp = { navController.popBackStack() },
                onOpenLog = { navController.navigate(LogDetailRoute(it)) { launchSingleTop = true } },
            )
        }
        composable<AllExercisesRoute> { entry ->
            AllExercisesScreenRoute(
                viewModel = providers.trends.allExercises(entry),
                trend = { providers.trends.selected(entry, it) },
                onNavigateUp = { navController.popBackStack() },
                onOpenLog = { navController.navigate(LogDetailRoute(it)) { launchSingleTop = true } },
            )
        }
        sessionPreviewRoute(navController, sessionPreviewViewModelProvider)
        muscleGroups()
    }
}

private fun NavHostController.openProgressLink(link: ProgressLink) {
    when (link) {
        is ProgressLink.Trend -> {
            val destination =
                TrendDestination(link.key.exerciseId, link.key.optionId, link.metric?.name, link.focusWorkoutId)
            navigate(destination) { launchSingleTop = true }
        }
    }
}
