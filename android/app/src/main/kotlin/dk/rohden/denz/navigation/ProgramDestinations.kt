package dk.rohden.denz.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.compose.navigation
import androidx.navigation.toRoute
import dk.rohden.denz.calendar.ui.CalendarViewModel
import dk.rohden.denz.exercises.ui.ExercisePickerViewModel
import dk.rohden.denz.exercises.ui.ExerciseTitle
import dk.rohden.denz.exercises.ui.labelResourceId
import dk.rohden.denz.plan.ui.PlanPrompts
import dk.rohden.denz.portable.data.ImportTarget
import dk.rohden.denz.portable.ui.rememberImportPicker
import dk.rohden.denz.portable.ui.rememberShareSheet
import dk.rohden.denz.programs.ui.ProgramEditorViewModel
import dk.rohden.denz.programs.ui.ProgramPanes
import dk.rohden.denz.programs.ui.ProgramPanesNavigation
import dk.rohden.denz.programs.ui.ProgramsViewModel

/** Where the screen below a closed editor finds the program to delete or copy, which it can then show. */
private const val DELETED_PROGRAM_ID = "deletedProgramId"
private const val COPIED_PROGRAM_ID = "copiedProgramId"
private const val STARTED_PROGRAM_ID = "startedProgramId"

/** The snackbars of the Programs tab on [opener], which also does what a program's editor asked of it. */
@Composable
internal fun programPrompts(
    opener: NavBackStackEntry,
    programs: ProgramsViewModel,
): PlanPrompts {
    val actions = programs.actions
    RequestFromEditor(opener, DELETED_PROGRAM_ID, actions::delete)
    RequestFromEditor(opener, COPIED_PROGRAM_ID, actions::copyAndOpen)
    RequestFromEditor(opener, STARTED_PROGRAM_ID) { actions.start(it, open = true) }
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

@Composable
internal fun calendarPrompts(calendar: CalendarViewModel): PlanPrompts {
    val state = calendar.uiState.collectAsStateWithLifecycle()
    val undo by remember { derivedStateOf { state.value.undoPrompt } }
    return PlanPrompts(
        undo = undo,
        onUndo = calendar::undoScheduleAction,
        onUndoPromptDismiss = calendar::dismissSchedulePrompt,
    )
}

private fun NavHostController.askOpener(
    request: String,
    programId: String,
    close: () -> Unit,
) {
    // Looked up on the tap: while a back gesture previews this screen, another one is still on top.
    previousBackStackEntry?.savedStateHandle?.set(request, programId)
    close()
}

/** [viewModelProvider] is given the graph's entry, which holds the id of the program. */
internal fun NavGraphBuilder.programEditorDestination(
    navController: NavHostController,
    viewModelProvider: @Composable (NavBackStackEntry) -> ProgramEditorViewModel,
    pickerViewModelProvider: @Composable () -> ExercisePickerViewModel,
) {
    navigation<ProgramEditorRoute>(startDestination = ProgramHomeRoute) {
        composable<ProgramHomeRoute> { entry ->
            val graph = remember(entry) { navController.getBackStackEntry<ProgramEditorRoute>() }
            val programId = remember(graph) { graph.toRoute<ProgramEditorRoute>().programId }
            val viewModel = viewModelProvider(graph)
            val close: () -> Unit = { navController.popBackStack<ProgramEditorRoute>(inclusive = true) }
            var addingTo by rememberSaveable { mutableStateOf<String?>(null) }
            var swapping by rememberSaveable { mutableStateOf<String?>(null) }
            // Kept while the file picker is open, which the system may show over a destroyed app.
            var targetKind by rememberSaveable { mutableStateOf<String?>(null) }
            var targetId by rememberSaveable { mutableStateOf<String?>(null) }
            val pickFile =
                rememberImportPicker {
                    navController.navigate(ImportRoute(it, targetKind, targetId)) { launchSingleTop = true }
                }
            val navigation =
                programPanesNavigation(
                    navController = navController,
                    programId = programId,
                    close = close,
                    onMissing = close,
                    onAddExercise = { addingTo = it },
                    onSwapExercise = { swapping = it },
                    onAddFromFile = {
                        viewModel.flush()
                        targetKind = it.kind.name
                        targetId = it.id
                        pickFile()
                    },
                    onShare = rememberShareSheet(),
                )
            ProgramPanes(
                viewModel = viewModel,
                navigation = navigation,
                exerciseTitle = { ExerciseTitle(it) },
                conventionLabel = { stringResource(it.labelResourceId) },
            )
            ProgramExercisePickerOverlay(
                visible = addingTo != null || swapping != null,
                content = {
                    ExercisePicker(
                        navController = navController,
                        opener = entry,
                        viewModelProvider = pickerViewModelProvider,
                        onPick = { picked ->
                            addingTo?.let { viewModel.callbacks.blocks.onAdd(it, picked.exerciseId, picked.optionId) }
                            swapping?.let { viewModel.callbacks.blocks.onSwap(it, picked.exerciseId, picked.optionId) }
                            addingTo = null
                            swapping = null
                        },
                        onDismiss = {
                            addingTo = null
                            swapping = null
                        },
                    )
                },
            )
        }
    }
}

private fun programPanesNavigation(
    navController: NavHostController,
    programId: String,
    close: () -> Unit,
    onMissing: () -> Unit,
    onAddExercise: (String) -> Unit,
    onSwapExercise: (String) -> Unit,
    onAddFromFile: (ImportTarget) -> Unit,
    onShare: (String) -> Unit,
) = ProgramPanesNavigation(
    onNavigateUp = { navController.popBackStack() },
    onMissing = onMissing,
    onCopy = { navController.askOpener(COPIED_PROGRAM_ID, programId, close) },
    onStartCopy = { navController.askOpener(STARTED_PROGRAM_ID, programId, close) },
    onDelete = { navController.askOpener(DELETED_PROGRAM_ID, programId, close) },
    onAddExercise = onAddExercise,
    onSwapExercise = onSwapExercise,
    onChangeRecovery = { muscleId ->
        navController.navigate(MuscleGroupEditorRoute(muscleId)) { launchSingleTop = true }
    },
    onAddFromFile = onAddFromFile,
    onShare = onShare,
)

@Composable
private fun ProgramExercisePickerOverlay(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (visible) Box(modifier) { content() }
}

internal fun NavHostController.openProgram(programId: String) {
    navigate(ProgramEditorRoute(programId)) { launchSingleTop = true }
}
