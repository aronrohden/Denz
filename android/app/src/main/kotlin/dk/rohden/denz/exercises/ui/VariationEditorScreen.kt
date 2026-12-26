package dk.rohden.denz.exercises.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R

/** [onMissing] is called when the variation to be edited does not exist. */
@Composable
fun VariationEditorRoute(
    viewModel: VariationEditorViewModel,
    onNavigateUp: () -> Unit,
    onMissing: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val leave by rememberUpdatedState(onMissing)
    LaunchedEffect(uiState.missing) { if (uiState.missing) leave() }
    VariationEditorScreen(uiState, viewModel::changeName, onNavigateUp, modifier)
}

@Composable
fun VariationEditorScreen(
    uiState: VariationEditorUiState,
    onNameChange: (String) -> Unit,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = if (uiState.isNew) R.string.variation_new_title else R.string.variation_title
    EditorScreen(stringResource(title), uiState.loaded && !uiState.missing, onNavigateUp, modifier) {
        NameField(
            storedName = uiState.name,
            isNew = uiState.isNew,
            error = uiState.nameError,
            duplicateArchivedError = R.string.variation_error_duplicate_archived,
            onNameChange = onNameChange,
        )
        UsageText(uiState.usedBy)
    }
}
