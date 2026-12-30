package dk.rohden.denz.home.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun HomeRoute(
    viewModel: HomeViewModel,
    modifier: Modifier = Modifier,
    workoutEntry: (@Composable () -> Unit)? = null,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val welcomeActions =
        remember(viewModel) {
            WelcomeActions(
                onNameChange = viewModel::saveDisplayName,
                onWeightUnitSelect = viewModel::selectWeightUnit,
                onDistanceUnitSelect = viewModel::selectDistanceUnit,
                onHandled = viewModel::markWelcomeHandled,
            )
        }
    HomeScreen(
        uiState = uiState,
        onRemoveRow = viewModel::removeRow,
        onRestoreRows = viewModel::restoreRows,
        onUndo = viewModel::undoRemoval,
        onUndoPromptDismiss = viewModel::undoPromptHandled,
        welcomeActions = welcomeActions,
        modifier = modifier,
        workoutEntry = workoutEntry,
    )
}
