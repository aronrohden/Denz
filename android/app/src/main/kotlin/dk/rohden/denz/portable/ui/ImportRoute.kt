package dk.rohden.denz.portable.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun ImportRoute(
    viewModel: ImportViewModel,
    onClose: () -> Unit,
    onOpen: (exerciseId: String) -> Unit,
    onOpenGym: (gymId: String) -> Unit,
    onOpenProgram: (programId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    ImportScreen(
        uiState = uiState,
        actions =
            ImportActions(
                onClose = onClose,
                onImport = viewModel::import,
                onOpen = onOpen,
                onOpenGym = onOpenGym,
                onOpenProgram = onOpenProgram,
                onUndo = viewModel::undo,
                onUndoPromptDismiss = viewModel::undoPromptHandled,
            ),
        modifier = modifier,
    )
}
