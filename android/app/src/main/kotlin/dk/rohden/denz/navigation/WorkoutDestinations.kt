package dk.rohden.denz.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavOptionsBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import dk.rohden.denz.exercises.ui.ExercisePickerViewModel
import dk.rohden.denz.exercises.ui.ExerciseTitle
import dk.rohden.denz.logdetail.ui.LogDetailViewModel
import dk.rohden.denz.summary.ui.WorkoutSummaryViewModel
import dk.rohden.denz.workout.ui.MiniBarViewModel
import dk.rohden.denz.workout.ui.MiniWorkoutBarRoute
import dk.rohden.denz.workout.ui.WorkoutViewModel
import dk.rohden.denz.logdetail.ui.LogDetailRoute as LogDetailScreenRoute
import dk.rohden.denz.summary.ui.WorkoutSummaryRoute as WorkoutSummaryScreenRoute
import dk.rohden.denz.workout.ui.WorkoutRoute as WorkoutScreenRoute

internal fun NavHostController.openWorkout(
    workoutId: String,
    options: NavOptionsBuilder.() -> Unit = {},
) = navigate(WorkoutRoute(workoutId)) {
    launchSingleTop = true
    options()
}

/** The way back to the active workout, on every screen but its own. */
internal fun miniWorkoutBar(
    navController: NavHostController,
    destination: NavDestination?,
    viewModelProvider: (@Composable () -> MiniBarViewModel)?,
): (@Composable () -> Unit)? {
    if (viewModelProvider == null || destination == null || destination.hasRoute<WorkoutRoute>()) return null
    return { MiniWorkoutBarRoute(viewModelProvider(), onOpen = { navController.openWorkout(it) }) }
}

/** The screen that back would return to, when it is a [T]. */
private inline fun <reified T : Any> NavHostController.routeBelow(): T? =
    previousBackStackEntry?.takeIf { it.destination.hasRoute<T>() }?.toRoute<T>()

/** Where a finished workout is shown, with the offer to undo the finish. */
internal fun afterFinishDestination(workoutId: String): Any = WorkoutSummaryRoute(workoutId, fromFinish = true)

internal fun NavGraphBuilder.workoutDestination(
    navController: NavHostController,
    viewModelProvider: @Composable (NavBackStackEntry) -> WorkoutViewModel,
    logDetailViewModelProvider: @Composable (NavBackStackEntry) -> LogDetailViewModel,
    summaryViewModelProvider: @Composable (NavBackStackEntry) -> WorkoutSummaryViewModel,
    pickerViewModelProvider: @Composable () -> ExercisePickerViewModel,
) {
    logDetailDestination(navController, logDetailViewModelProvider)
    summaryDestination(navController, summaryViewModelProvider)
    composable<WorkoutRoute> { entry ->
        WorkoutScreenRoute(
            viewModel = viewModelProvider(entry),
            onNavigateUp = { navController.popBackStack<WorkoutRoute>(inclusive = true) },
            onShowSummary = {
                navController.navigate(afterFinishDestination(entry.toRoute<WorkoutRoute>().workoutId)) {
                    popUpTo<WorkoutRoute> { inclusive = true }
                }
            },
            exerciseTitle = { ExerciseTitle(it) },
            exercisePicker = { onPick, onDismiss ->
                ExercisePicker(
                    navController = navController,
                    opener = entry,
                    viewModelProvider = pickerViewModelProvider,
                    onPick = { onPick(it.exerciseId, it.optionId) },
                    onDismiss = onDismiss,
                )
            },
        )
    }
}

private fun NavGraphBuilder.logDetailDestination(
    navController: NavHostController,
    viewModelProvider: @Composable (NavBackStackEntry) -> LogDetailViewModel,
) {
    composable<LogDetailRoute> { entry ->
        LogDetailScreenRoute(
            viewModel = viewModelProvider(entry),
            onNavigateUp = { navController.popBackStack<LogDetailRoute>(inclusive = true) },
            onActive = { workoutId ->
                // A summary below the log goes too, so that finishing again never leaves two.
                val aboveSummary =
                    navController.previousBackStackEntry?.destination?.hasRoute<WorkoutSummaryRoute>() == true
                navController.openWorkout(workoutId) {
                    if (aboveSummary) {
                        popUpTo<WorkoutSummaryRoute> { inclusive = true }
                    } else {
                        popUpTo<LogDetailRoute> { inclusive = true }
                    }
                }
            },
            onOpenProgram = navController::openProgram,
            onOpenSummary = {
                val workoutId = entry.toRoute<LogDetailRoute>().workoutId
                // The log and the summary of one workout never stack on each other.
                if (navController.routeBelow<WorkoutSummaryRoute>()?.workoutId == workoutId) {
                    navController.popBackStack<LogDetailRoute>(inclusive = true)
                } else {
                    navController.navigate(WorkoutSummaryRoute(workoutId, fromFinish = false)) {
                        launchSingleTop = true
                    }
                }
            },
            exerciseTitle = { ExerciseTitle(it) },
        )
    }
}

private fun NavGraphBuilder.summaryDestination(
    navController: NavHostController,
    viewModelProvider: @Composable (NavBackStackEntry) -> WorkoutSummaryViewModel,
) {
    composable<WorkoutSummaryRoute> { entry ->
        WorkoutSummaryScreenRoute(
            viewModel = viewModelProvider(entry),
            onEditLog = {
                val workoutId = entry.toRoute<WorkoutSummaryRoute>().workoutId
                if (navController.routeBelow<LogDetailRoute>()?.workoutId == workoutId) {
                    navController.popBackStack<WorkoutSummaryRoute>(inclusive = true)
                } else {
                    navController.navigate(LogDetailRoute(workoutId)) { launchSingleTop = true }
                }
            },
            onDone = { navController.popBackStack<WorkoutSummaryRoute>(inclusive = true) },
            onActive = { workoutId ->
                navController.openWorkout(workoutId) { popUpTo<WorkoutSummaryRoute> { inclusive = true } }
            },
        )
    }
}
