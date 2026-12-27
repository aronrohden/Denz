package dk.rohden.denz.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.compose.navigation
import androidx.navigation.toRoute
import dk.rohden.denz.exercises.ui.ExercisePickerViewModel
import dk.rohden.denz.exercises.ui.ExerciseTitle
import dk.rohden.denz.exercises.ui.labelResourceId
import dk.rohden.denz.programs.ui.BlockEditorNavigation
import dk.rohden.denz.programs.ui.ProgramEditorViewModel
import dk.rohden.denz.programs.ui.SessionNavigation
import dk.rohden.denz.programs.ui.SessionRoute
import dk.rohden.denz.programs.ui.BlockEditorRoute as BlockEditorScreenRoute
import dk.rohden.denz.programs.ui.ProgramRoute as ProgramHomeScreenRoute

/** The picker adds a block; any other value is the id of the block whose exercise it swaps. */
private const val ADDING = ""

/** [viewModelProvider] is given the graph's entry, which the screens of one editor share. */
internal fun NavGraphBuilder.programEditorDestination(
    navController: NavHostController,
    viewModelProvider: @Composable (NavBackStackEntry) -> ProgramEditorViewModel,
    pickerViewModelProvider: @Composable () -> ExercisePickerViewModel,
) {
    navigation<ProgramEditorRoute>(startDestination = ProgramHomeRoute) {
        composable<ProgramHomeRoute> { entry ->
            val graph = remember(entry) { navController.getBackStackEntry<ProgramEditorRoute>() }
            ProgramHomeScreenRoute(
                viewModel = viewModelProvider(graph),
                onNavigateUp = { navController.popBackStack() },
                onMissing = { navController.popBackStack<ProgramEditorRoute>(inclusive = true) },
                onOpenSession = { navController.navigate(SessionEditorRoute(it)) { launchSingleTop = true } },
            )
        }
        composable<SessionEditorRoute> { entry ->
            val graph = remember(entry) { navController.getBackStackEntry<ProgramEditorRoute>() }
            val viewModel = viewModelProvider(graph)
            val sessionId = entry.toRoute<SessionEditorRoute>().sessionId
            var picking by rememberSaveable { mutableStateOf<String?>(null) }
            SessionRoute(
                viewModel = viewModel,
                sessionId = sessionId,
                exerciseTitle = { ExerciseTitle(it) },
                navigation =
                    SessionNavigation(
                        onNavigateUp = { navController.popBackStack() },
                        onMissing = { navController.popBackStack(entry.destination.id, inclusive = true) },
                        onAddExercise = { picking = ADDING },
                        onSwapExercise = { picking = it },
                        onOpenBlock = { navController.navigate(BlockEditorRoute(it)) { launchSingleTop = true } },
                    ),
            )
            picking?.let { target ->
                ExercisePicker(
                    navController = navController,
                    opener = entry,
                    viewModelProvider = pickerViewModelProvider,
                    onPick = {
                        if (target == ADDING) {
                            viewModel.callbacks.blocks.onAdd(sessionId, it.exerciseId, it.optionId)
                        } else {
                            viewModel.callbacks.blocks.onSwap(target, it.exerciseId, it.optionId)
                        }
                        picking = null
                    },
                    onDismiss = { picking = null },
                )
            }
        }
        blockEditorDestination(navController, viewModelProvider, pickerViewModelProvider)
    }
}

private fun NavGraphBuilder.blockEditorDestination(
    navController: NavHostController,
    viewModelProvider: @Composable (NavBackStackEntry) -> ProgramEditorViewModel,
    pickerViewModelProvider: @Composable () -> ExercisePickerViewModel,
) {
    composable<BlockEditorRoute> { entry ->
        val graph = remember(entry) { navController.getBackStackEntry<ProgramEditorRoute>() }
        val viewModel = viewModelProvider(graph)
        val blockId = entry.toRoute<BlockEditorRoute>().blockId
        var swapping by rememberSaveable { mutableStateOf(false) }
        BlockEditorScreenRoute(
            viewModel = viewModel,
            blockId = blockId,
            navigation =
                BlockEditorNavigation(
                    onNavigateUp = { navController.popBackStack() },
                    onMissing = { navController.popBackStack(entry.destination.id, inclusive = true) },
                    onSwapExercise = { swapping = true },
                ),
            exerciseTitle = { ExerciseTitle(it) },
            conventionLabel = { stringResource(it.labelResourceId) },
        )
        if (swapping) {
            ExercisePicker(
                navController = navController,
                opener = entry,
                viewModelProvider = pickerViewModelProvider,
                onPick = {
                    viewModel.callbacks.blocks.onSwap(blockId, it.exerciseId, it.optionId)
                    swapping = false
                },
                onDismiss = { swapping = false },
            )
        }
    }
}

internal fun NavHostController.openProgram(programId: String) {
    navigate(ProgramEditorRoute(programId)) { launchSingleTop = true }
}
