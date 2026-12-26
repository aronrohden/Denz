package dk.rohden.denz.exercises.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.data.masterdata.Variation

@Composable
fun VariationsRoute(
    viewModel: VariationsViewModel,
    onNavigateUp: () -> Unit,
    onAdd: () -> Unit,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    VariationsScreen(uiState, onNavigateUp, onAdd, onOpen, modifier)
}

@Composable
fun VariationsScreen(
    uiState: VariationsUiState,
    onNavigateUp: () -> Unit,
    onAdd: () -> Unit,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    ManagementScreen(
        title = stringResource(R.string.variation_list_title),
        addLabel = stringResource(R.string.variation_add),
        items = uiState.variations,
        itemKey = Variation::id,
        onNavigateUp = onNavigateUp,
        onAdd = onAdd,
        modifier = modifier,
    ) { variation ->
        ManagementRow(name = variation.name, onClick = { onOpen(variation.id) })
    }
}
