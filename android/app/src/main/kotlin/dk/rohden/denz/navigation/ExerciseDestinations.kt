package dk.rohden.denz.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import dk.rohden.denz.exercises.ui.ExerciseEditorViewModel
import dk.rohden.denz.exercises.ui.ExerciseEditorRoute as ExerciseEditorScreenRoute

/** An exercise that does not exist closes its editor. */
internal fun NavGraphBuilder.exerciseEditorDestination(
    navController: NavHostController,
    viewModelProvider: @Composable () -> ExerciseEditorViewModel,
) {
    composable<ExerciseEditorRoute> { entry ->
        ExerciseEditorScreenRoute(
            viewModel = viewModelProvider(),
            onNavigateUp = { navController.popBackStack() },
            onMissing = { navController.popBackStack(entry.destination.id, inclusive = true) },
        )
    }
}
