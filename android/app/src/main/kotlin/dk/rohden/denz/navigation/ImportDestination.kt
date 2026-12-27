package dk.rohden.denz.navigation

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import dk.rohden.denz.portable.ui.ImportViewModel
import dk.rohden.denz.portable.ui.ImportRoute as ImportScreenRoute

internal fun NavGraphBuilder.importDestination(
    navController: NavHostController,
    viewModelProvider: @Composable () -> ImportViewModel,
) {
    composable<ImportRoute> {
        val activity = LocalActivity.current
        // The new item's editor goes on top of Plan, so that leaving it stays in the app.
        val openInPlan: (Any) -> Unit = { editor ->
            // Home is the base that tab switches return to, and is missing when another app opened the file.
            if (navController.previousBackStackEntry == null) {
                navController.navigate(HomeGraph) { popUpTo<ImportRoute> { inclusive = true } }
            }
            // Profile is left out, or its tab would bring the editor back.
            navController.navigate(PlanGraph) { popUpTo<HomeRoute>() }
            navController.navigate(editor)
        }
        ImportScreenRoute(
            viewModel = viewModelProvider(),
            onClose = {
                // With nothing beneath, another app opened the file and the screen is all of this instance.
                if (navController.previousBackStackEntry == null) {
                    activity?.finish()
                } else {
                    // By route, so that closing twice never leaves the screen beneath too.
                    navController.popBackStack<ImportRoute>(inclusive = true)
                }
            },
            onOpen = { openInPlan(ExerciseEditorRoute(it)) },
            onOpenGym = { openInPlan(GymEditorRoute(it)) },
            onOpenProgram = { openInPlan(ProgramEditorRoute(it)) },
        )
    }
}
