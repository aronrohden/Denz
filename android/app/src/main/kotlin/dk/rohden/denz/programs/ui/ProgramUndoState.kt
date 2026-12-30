package dk.rohden.denz.programs.ui

import androidx.compose.runtime.Composable
import dk.rohden.denz.designsystem.UndoPrompt

internal data class ProgramUndoState(
    val prompt: UndoPrompt?,
    val onUndo: (Long) -> Unit,
    val onDismiss: (Long) -> Unit,
)

@Composable
internal fun programUndoState(
    uiState: ProgramUiState,
    callbacks: ProgramCallbacks,
): ProgramUndoState {
    val schedulePrompt = uiState.schedule.undoPrompt?.takeUnless { uiState.sheetShown }
    return ProgramUndoState(
        prompt = schedulePrompt ?: uiState.undo?.takeUnless { uiState.sheetShown }?.let { undoPrompt(it) },
        onUndo = { promptId ->
            if (schedulePrompt?.id == promptId) callbacks.onScheduleUndo(promptId) else callbacks.onUndo(promptId)
        },
        onDismiss = { promptId ->
            if (schedulePrompt?.id ==
                promptId
            ) {
                callbacks.onScheduleUndoDismiss(promptId)
            } else {
                callbacks.onUndoDismiss(promptId)
            }
        },
    )
}

private val ProgramUiState.sheetShown: Boolean
    get() = settings != null || rename != null || time != null
