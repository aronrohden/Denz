package dk.rohden.denz.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import dk.rohden.denz.exercises.ui.ExerciseTitle
import dk.rohden.denz.workout.ui.WorkoutViewModel
import dk.rohden.denz.workout.ui.WorkoutRoute as WorkoutScreenRoute

internal fun NavHostController.openWorkout(workoutId: String) =
    navigate(WorkoutRoute(workoutId)) { launchSingleTop = true }

internal fun NavGraphBuilder.workoutDestination(
    navController: NavHostController,
    viewModelProvider: @Composable (NavBackStackEntry) -> WorkoutViewModel,
) {
    composable<WorkoutRoute> { entry ->
        WorkoutScreenRoute(
            viewModel = viewModelProvider(entry),
            onNavigateUp = { navController.popBackStack<WorkoutRoute>(inclusive = true) },
            exerciseTitle = { ExerciseTitle(it) },
        )
    }
}
