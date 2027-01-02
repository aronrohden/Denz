package dk.rohden.denz.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import dk.rohden.denz.exercises.ui.MuscleGroupEditorViewModel
import dk.rohden.denz.exercises.ui.MuscleGroupsViewModel
import dk.rohden.denz.exercises.ui.MuscleGroupEditorRoute as MuscleGroupEditorScreenRoute
import dk.rohden.denz.exercises.ui.MuscleGroupsRoute as MuscleGroupsScreenRoute

/**
 * The editor of one muscle group, and the list that it needs: any graph can include them, so that back returns to the
 * screen that linked to the group. A group that does not exist is replaced by the list.
 */
fun NavGraphBuilder.muscleGroupEditorDestination(
    navController: NavHostController,
    listViewModelProvider: @Composable () -> MuscleGroupsViewModel,
    editorViewModelProvider: @Composable () -> MuscleGroupEditorViewModel,
) {
    composable<MuscleGroupsRoute> {
        MuscleGroupsScreenRoute(
            viewModel = listViewModelProvider(),
            onNavigateUp = { navController.popBackStack() },
            onAdd = { navController.navigate(MuscleGroupEditorRoute()) { launchSingleTop = true } },
            onOpen = { navController.navigate(MuscleGroupEditorRoute(it)) { launchSingleTop = true } },
        )
    }
    composable<MuscleGroupEditorRoute> { entry ->
        MuscleGroupEditorScreenRoute(
            viewModel = editorViewModelProvider(),
            onNavigateUp = { navController.popBackStack() },
            onMissing = {
                navController.navigate(MuscleGroupsRoute) {
                    popUpTo(entry.destination.id) { inclusive = true }
                    launchSingleTop = true
                }
            },
        )
    }
}

/** The muscle group screens, which the graphs that link to a group include. */
internal fun muscleGroupGraph(
    navController: NavHostController,
    listViewModelProvider: @Composable () -> MuscleGroupsViewModel,
    editorViewModelProvider: @Composable () -> MuscleGroupEditorViewModel,
): NavGraphBuilder.() -> Unit =
    { muscleGroupEditorDestination(navController, listViewModelProvider, editorViewModelProvider) }
