package dk.rohden.denz.programs.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.ListDetailExtraPanes
import dk.rohden.denz.designsystem.OpenPane
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.portable.data.ImportTarget
import dk.rohden.denz.portable.data.TargetKind
import dk.rohden.denz.recovery.ui.MoveDaySheet
import dk.rohden.denz.recovery.ui.RefusalSheet
import kotlinx.coroutines.flow.StateFlow

const val STRUCTURE_PANE_TAG = "structure_pane"
const val SESSION_PANE_TAG = "session_pane"
const val BLOCK_PANE_TAG = "block_pane"

/** Where the panes of a program's editor lead. */
data class ProgramPanesNavigation(
    val onNavigateUp: () -> Unit = {},
    val onMissing: () -> Unit = {},
    val onCopy: () -> Unit = {},
    /** Starts a copy of a default program. */
    val onStartCopy: () -> Unit = {},
    val onDelete: () -> Unit = {},
    /** The session an exercise is picked for. */
    val onAddExercise: (String) -> Unit = {},
    /** The block whose exercise is swapped. */
    val onSwapExercise: (String) -> Unit = {},
    val onChangeRecovery: (String) -> Unit = {},
    val onAddFromFile: (ImportTarget) -> Unit = {},
    /** Hands a finished file to the share sheet. */
    val onShare: (file: String) -> Unit = {},
)

/** The program, the selected session and the selected block, side by side as far as the window has room. */
@Composable
fun ProgramPanes(
    viewModel: ProgramEditorViewModel,
    navigation: ProgramPanesNavigation,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
    conventionLabel: @Composable (WeightConvention) -> String,
    modifier: Modifier = Modifier,
) {
    val sharedFile by viewModel.shares.file.collectAsStateWithLifecycle()
    val currentNavigation by rememberUpdatedState(navigation)
    LaunchedEffect(sharedFile) {
        sharedFile?.let {
            currentNavigation.onShare(it)
            viewModel.shares.onShared()
        }
    }
    ListDetailExtraPanes(
        emptyDetail = stringResource(R.string.program_pane_no_session),
        emptyExtra = stringResource(R.string.program_pane_no_block),
        // Closing the number edited in place also stores what is still being typed.
        onLeave = viewModel.callbacks.blocks.onInlineClose,
        modifier = modifier,
        listPane = structurePane(viewModel, navigation),
        detailPane = sessionPane(viewModel, navigation, exerciseTitle),
        extraPane = blockPane(viewModel, navigation, exerciseTitle, conventionLabel),
    )
    ProgramRecoverySheets(
        uiState = viewModel.uiState,
        callbacks = viewModel.callbacks,
        onChangeRecovery = navigation.onChangeRecovery,
    )
}

/** Collect modal recovery state separately so opening or updating a sheet does not rebuild the pane lambdas. */
@Composable
private fun ProgramRecoverySheets(
    uiState: StateFlow<ProgramUiState>,
    callbacks: ProgramCallbacks,
    onChangeRecovery: (String) -> Unit,
) {
    val state by uiState.collectAsStateWithLifecycle()
    state.moveDay?.let { moveDay ->
        MoveDaySheet(
            state = moveDay,
            onDismiss = callbacks.recovery.onMoveDayDismiss,
            onChoose = { position ->
                if (position.clearsConflict != null && !position.unavailable) {
                    callbacks.recovery.onMoveDayDismiss()
                    callbacks.days.onReorder(moveDay.dayId, position.orderedDayIds)
                }
            },
        )
    }
    state.refusal?.let { refusal ->
        RefusalSheet(
            state = refusal,
            onDismiss = callbacks.recovery.onRefusalDismiss,
            onChangeRecovery = onChangeRecovery,
            onRecoveryModeSelect = callbacks.recovery.onRecoveryModeSelect,
        )
    }
}

// The panes' content is built outside of composition, so that one ViewModel serves all three.
private fun structurePane(
    viewModel: ProgramEditorViewModel,
    navigation: ProgramPanesNavigation,
): @Composable (OpenPane) -> Unit =
    { pane ->
        ProgramRoute(
            viewModel = viewModel,
            navigation =
                ProgramNavigation(
                    onNavigateUp = navigation.onNavigateUp,
                    onMissing = navigation.onMissing,
                    onOpenSession = pane.open,
                    onChangeRecovery = navigation.onChangeRecovery,
                    onCopy = navigation.onCopy,
                    onStartCopy = navigation.onStartCopy,
                    onDelete = navigation.onDelete,
                    onAddFromFile = navigation.onAddFromFile,
                ),
            modifier = Modifier.testTag(STRUCTURE_PANE_TAG),
            showsPrompts = pane.showsPrompts,
        )
    }

private fun sessionPane(
    viewModel: ProgramEditorViewModel,
    navigation: ProgramPanesNavigation,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
): @Composable (String, OpenPane) -> Unit =
    { sessionId, pane ->
        SessionRoute(
            viewModel = viewModel,
            sessionId = sessionId,
            navigation =
                SessionNavigation(
                    onNavigateUp = pane.onBack,
                    onMissing = pane.close,
                    onAddExercise = { navigation.onAddExercise(sessionId) },
                    onSwapExercise = navigation.onSwapExercise,
                    onChangeRecovery = navigation.onChangeRecovery,
                    onOpenBlock = pane.open,
                    onAddFromFile = { navigation.onAddFromFile(ImportTarget(TargetKind.SESSION, sessionId)) },
                ),
            exerciseTitle = exerciseTitle,
            modifier = Modifier.testTag(SESSION_PANE_TAG),
            showsPrompts = pane.showsPrompts,
            // The program beside the session shows the sheets of both.
            showsTimeSheet = pane.onBack != null,
        )
    }

private fun blockPane(
    viewModel: ProgramEditorViewModel,
    navigation: ProgramPanesNavigation,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
    conventionLabel: @Composable (WeightConvention) -> String,
): @Composable (String, OpenPane) -> Unit =
    { blockId, pane ->
        BlockEditorRoute(
            viewModel = viewModel,
            blockId = blockId,
            navigation =
                BlockEditorNavigation(
                    onNavigateUp = pane.onBack,
                    upLabel =
                        if (pane.coversDetailBesideList) {
                            R.string.program_pane_back_to_session
                        } else {
                            R.string.action_navigate_up
                        },
                    onMissing = pane.close,
                    onSwapExercise = { navigation.onSwapExercise(blockId) },
                ),
            exerciseTitle = exerciseTitle,
            conventionLabel = conventionLabel,
            modifier = Modifier.testTag(BLOCK_PANE_TAG),
            showsPrompts = pane.showsPrompts,
        )
    }
