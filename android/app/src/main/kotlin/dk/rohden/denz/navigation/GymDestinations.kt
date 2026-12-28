package dk.rohden.denz.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import dk.rohden.denz.gyms.ui.GymEditorViewModel
import dk.rohden.denz.gyms.ui.GymEditorRoute as GymEditorScreenRoute

/** Where the screen below a closed editor finds the gym to delete, so that it can offer the undo. */
private const val DELETED_GYM_ID = "deletedGymId"

/** A gym that does not exist closes its editor. */
internal fun NavGraphBuilder.gymEditorDestination(
    navController: NavHostController,
    viewModelProvider: @Composable () -> GymEditorViewModel,
) {
    composable<GymEditorRoute> { entry ->
        val opener = remember(entry) { navController.previousBackStackEntry }
        val close: () -> Unit = { navController.popBackStack(entry.destination.id, inclusive = true) }
        GymEditorScreenRoute(
            viewModel = viewModelProvider(),
            onNavigateUp = { navController.popBackStack() },
            onDelete = {
                opener?.savedStateHandle?.set(DELETED_GYM_ID, it)
                close()
            },
            onMissing = close,
        )
    }
}

/** Calls [delete] on [opener] for a gym whose editor asked for it. */
@Composable
internal fun DeleteFromGymEditor(
    opener: NavBackStackEntry,
    delete: (String) -> Unit,
) = RequestFromEditor(opener, DELETED_GYM_ID, delete)
