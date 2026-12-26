package dk.rohden.denz.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import dk.rohden.denz.exercises.ui.EquipmentEditorViewModel
import dk.rohden.denz.exercises.ui.EquipmentListViewModel
import dk.rohden.denz.exercises.ui.EquipmentEditorRoute as EquipmentEditorScreenRoute
import dk.rohden.denz.exercises.ui.EquipmentListRoute as EquipmentListScreenRoute

/** A type that does not exist is replaced by the list. */
internal fun NavGraphBuilder.equipmentDestinations(
    navController: NavHostController,
    listViewModelProvider: @Composable () -> EquipmentListViewModel,
    editorViewModelProvider: @Composable () -> EquipmentEditorViewModel,
) {
    composable<EquipmentListRoute> {
        EquipmentListScreenRoute(
            viewModel = listViewModelProvider(),
            onNavigateUp = { navController.popBackStack() },
            onAdd = { navController.navigate(EquipmentEditorRoute()) { launchSingleTop = true } },
            onOpen = { navController.navigate(EquipmentEditorRoute(it)) { launchSingleTop = true } },
        )
    }
    composable<EquipmentEditorRoute> { entry ->
        EquipmentEditorScreenRoute(
            viewModel = editorViewModelProvider(),
            onNavigateUp = { navController.popBackStack() },
            onMissing = {
                navController.navigate(EquipmentListRoute) {
                    popUpTo(entry.destination.id) { inclusive = true }
                    launchSingleTop = true
                }
            },
        )
    }
}
