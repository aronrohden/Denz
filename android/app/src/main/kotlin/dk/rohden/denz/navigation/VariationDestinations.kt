package dk.rohden.denz.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import dk.rohden.denz.exercises.ui.VariationEditorViewModel
import dk.rohden.denz.exercises.ui.VariationsViewModel
import dk.rohden.denz.exercises.ui.VariationEditorRoute as VariationEditorScreenRoute
import dk.rohden.denz.exercises.ui.VariationsRoute as VariationsScreenRoute

/** A variation that does not exist is replaced by the list. */
internal fun NavGraphBuilder.variationDestinations(
    navController: NavHostController,
    listViewModelProvider: @Composable () -> VariationsViewModel,
    editorViewModelProvider: @Composable () -> VariationEditorViewModel,
) {
    composable<VariationsRoute> {
        VariationsScreenRoute(
            viewModel = listViewModelProvider(),
            onNavigateUp = { navController.popBackStack() },
            onAdd = { navController.navigate(VariationEditorRoute()) { launchSingleTop = true } },
            onOpen = { navController.navigate(VariationEditorRoute(it)) { launchSingleTop = true } },
        )
    }
    composable<VariationEditorRoute> { entry ->
        VariationEditorScreenRoute(
            viewModel = editorViewModelProvider(),
            onNavigateUp = { navController.popBackStack() },
            onMissing = {
                navController.navigate(VariationsRoute) {
                    popUpTo(entry.destination.id) { inclusive = true }
                    launchSingleTop = true
                }
            },
        )
    }
}
