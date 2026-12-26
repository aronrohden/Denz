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
            onOpen = {
                // The editor goes on top of the Exercises list, so that leaving it stays in the app.
                navController.navigate(PlanGraph) { popUpTo<ImportRoute> { inclusive = true } }
                navController.navigate(ExerciseEditorRoute(it))
            },
        )
    }
}
