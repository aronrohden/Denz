package dk.rohden.denz.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.compose.navigation
import androidx.navigation.toRoute
import dk.rohden.denz.exercises.ui.ExercisePickerViewModel
import dk.rohden.denz.exercises.ui.ExerciseTitle
import dk.rohden.denz.exercises.ui.labelResourceId
import dk.rohden.denz.plan.ui.PlanPrompts
import dk.rohden.denz.programs.ui.BlockEditorNavigation
import dk.rohden.denz.programs.ui.ProgramEditorViewModel
import dk.rohden.denz.programs.ui.ProgramNavigation
import dk.rohden.denz.programs.ui.ProgramsViewModel
import dk.rohden.denz.programs.ui.SessionNavigation
import dk.rohden.denz.programs.ui.SessionRoute
import dk.rohden.denz.programs.ui.BlockEditorRoute as BlockEditorScreenRoute
import dk.rohden.denz.programs.ui.ProgramRoute as ProgramHomeScreenRoute

/** The picker adds a block; any other value is the id of the block whose exercise it swaps. */
private const val ADDING = ""

/** Where the screen below a closed editor finds the program to delete or copy, which it can then show. */
private const val DELETED_PROGRAM_ID = "deletedProgramId"
private const val COPIED_PROGRAM_ID = "copiedProgramId"

/** The snackbars of the Programs tab on [opener], which also does what a program's editor asked of it. */
@Composable
internal fun programPrompts(
    opener: NavBackStackEntry,
    programs: ProgramsViewModel,
): PlanPrompts {
    val actions = programs.actions
    RequestFromEditor(opener, DELETED_PROGRAM_ID, actions::delete)
    RequestFromEditor(opener, COPIED_PROGRAM_ID, actions::copyAndOpen)
    val state = programs.uiState.collectAsStateWithLifecycle()
    // Only a changed prompt recomposes the screen, not every change of the list.
    val undo by remember { derivedStateOf { state.value.undo } }
    val message by remember { derivedStateOf { state.value.message } }
    return PlanPrompts(
        undo = undo,
        onUndo = actions::undoDelete,
        onUndoPromptDismiss = actions::dismiss,
        message = message,
        onMessageDismiss = actions::dismiss,
    )
}

/** [viewModelProvider] is given the graph's entry, which the screens of one editor share. */
internal fun NavGraphBuilder.programEditorDestination(
    navController: NavHostController,
    viewModelProvider: @Composable (NavBackStackEntry) -> ProgramEditorViewModel,
    pickerViewModelProvider: @Composable () -> ExercisePickerViewModel,
) {
    navigation<ProgramEditorRoute>(startDestination = ProgramHomeRoute) {
        programHomeDestination(navController, viewModelProvider)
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

private fun NavGraphBuilder.programHomeDestination(
    navController: NavHostController,
    viewModelProvider: @Composable (NavBackStackEntry) -> ProgramEditorViewModel,
) {
    composable<ProgramHomeRoute> { entry ->
        val graph = remember(entry) { navController.getBackStackEntry<ProgramEditorRoute>() }
        val programId = remember(graph) { graph.toRoute<ProgramEditorRoute>().programId }
        val close: () -> Unit = { navController.popBackStack<ProgramEditorRoute>(inclusive = true) }
        val closeAsking = { request: String ->
            // Looked up on the tap: while a back gesture previews this screen, another one is still on top.
            navController.previousBackStackEntry?.savedStateHandle?.set(request, programId)
            close()
        }
        ProgramHomeScreenRoute(
            viewModel = viewModelProvider(graph),
            navigation =
                ProgramNavigation(
                    onNavigateUp = { navController.popBackStack() },
                    onMissing = close,
                    onOpenSession = { navController.navigate(SessionEditorRoute(it)) { launchSingleTop = true } },
                    onCopy = { closeAsking(COPIED_PROGRAM_ID) },
                    onDelete = { closeAsking(DELETED_PROGRAM_ID) },
                ),
        )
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
