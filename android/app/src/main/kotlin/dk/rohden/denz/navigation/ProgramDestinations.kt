package dk.rohden.denz.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.compose.navigation
import dk.rohden.denz.programs.ui.ProgramEditorViewModel
import dk.rohden.denz.programs.ui.ProgramRoute as ProgramHomeScreenRoute

/** [viewModelProvider] is given the graph's entry, which the screens of one editor share. */
internal fun NavGraphBuilder.programEditorDestination(
    navController: NavHostController,
    viewModelProvider: @Composable (NavBackStackEntry) -> ProgramEditorViewModel,
) {
    navigation<ProgramEditorRoute>(startDestination = ProgramHomeRoute) {
        composable<ProgramHomeRoute> { entry ->
            val graph = remember(entry) { navController.getBackStackEntry<ProgramEditorRoute>() }
            ProgramHomeScreenRoute(
                viewModel = viewModelProvider(graph),
                onNavigateUp = { navController.popBackStack() },
                onMissing = { navController.popBackStack<ProgramEditorRoute>(inclusive = true) },
            )
        }
    }
}

internal fun NavHostController.openProgram(programId: String) {
    navigate(ProgramEditorRoute(programId)) { launchSingleTop = true }
}
