package dk.rohden.denz.exercises.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.data.masterdata.MuscleGroup

@Composable
fun MuscleGroupsRoute(
    viewModel: MuscleGroupsViewModel,
    onNavigateUp: () -> Unit,
    onAdd: () -> Unit,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    MuscleGroupsScreen(uiState, onNavigateUp, onAdd, onOpen, modifier)
}

@Composable
fun MuscleGroupsScreen(
    uiState: MuscleGroupsUiState,
    onNavigateUp: () -> Unit,
    onAdd: () -> Unit,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    ManagementScreen(
        title = stringResource(R.string.muscle_groups_title),
        addLabel = stringResource(R.string.muscle_group_add),
        items = uiState.groups,
        itemKey = MuscleGroup::id,
        onNavigateUp = onNavigateUp,
        onAdd = onAdd,
        modifier = modifier,
    ) { group ->
        ManagementRow(
            name = group.name,
            onClick = { onOpen(group.id) },
            supportingText = recoveryText(group.recoveryHours),
            description =
                stringResource(R.string.muscle_group_row_description, group.name, spokenHours(group.recoveryHours)),
        )
    }
}
