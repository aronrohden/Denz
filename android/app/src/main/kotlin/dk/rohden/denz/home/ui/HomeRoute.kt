package dk.rohden.denz.home.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun HomeRoute(
    viewModel: HomeViewModel,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    HomeScreen(
        uiState = uiState,
        onRemoveRow = viewModel::removeRow,
        onRestoreRows = viewModel::restoreRows,
        onUndo = viewModel::undoRemoval,
        onUndoPromptDismiss = viewModel::undoPromptHandled,
        modifier = modifier,
    )
}
