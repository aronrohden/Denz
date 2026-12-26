package dk.rohden.denz.exercises.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.data.masterdata.MuscleGroup
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.PinnedActionBar
import dk.rohden.denz.designsystem.ShowBarsAtContentTop
import dk.rohden.denz.designsystem.cappedContentWidth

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
    DenzScaffold(
        title = stringResource(R.string.muscle_groups_title),
        modifier = modifier,
        navigationIcon = {
            DenzIconButton(
                icon = DenzIcons.NavigateUp.drawable,
                label = stringResource(R.string.action_navigate_up),
                onClick = onNavigateUp,
            )
        },
        pinnedActions = {
            PinnedActionBar {
                Button(onClick = onAdd) { Text(stringResource(R.string.muscle_group_add)) }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            val listState = rememberLazyListState()
            ShowBarsAtContentTop(listState)
            LazyColumn(
                modifier = Modifier.cappedContentWidth().align(Alignment.TopCenter),
                state = listState,
                contentPadding = padding,
            ) {
                items(uiState.groups, key = { it.id }, contentType = { "muscle_group" }) { group ->
                    MuscleGroupRow(group, onClick = { onOpen(group.id) })
                }
            }
        }
    }
}

@Composable
private fun MuscleGroupRow(
    group: MuscleGroup,
    onClick: () -> Unit,
) {
    val description =
        stringResource(R.string.muscle_group_row_description, group.name, spokenHours(group.recoveryHours))
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .heightIn(min = 48.dp)
            .padding(horizontal = 24.dp, vertical = 12.dp),
    ) {
        Text(
            text = group.name,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = recoveryText(group.recoveryHours),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
