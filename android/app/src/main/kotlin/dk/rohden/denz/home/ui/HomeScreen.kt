package dk.rohden.denz.home.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.PillRow
import dk.rohden.denz.designsystem.PinnedActionBar
import dk.rohden.denz.designsystem.ShowBarsAtContentTop
import dk.rohden.denz.designsystem.TopBarAction

@Composable
fun HomeScreen(
    uiState: HomeUiState,
    onRemoveRow: (Int) -> Unit,
    onRestoreRows: () -> Unit,
    onUndo: (Long) -> Unit,
    onUndoPromptDismiss: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    DenzScaffold(
        title = stringResource(R.string.home_title),
        modifier = modifier,
        actions =
            listOf(
                TopBarAction(DenzIcons.Search, stringResource(R.string.action_search), onClick = {}),
                TopBarAction(DenzIcons.Sort, stringResource(R.string.action_sort), onClick = {}),
                TopBarAction(DenzIcons.Delete, stringResource(R.string.home_remove_first_row)) {
                    uiState.rows.firstOrNull()?.let { onRemoveRow(it.id) }
                },
            ),
        pinnedActions = {
            PinnedActionBar { Button(onClick = onRestoreRows) { Text(stringResource(R.string.home_restore_rows)) } }
        },
        undoPrompt = uiState.undoPrompt,
        onUndo = onUndo,
        onUndoPromptDismiss = onUndoPromptDismiss,
    ) { padding ->
        val listState = rememberLazyListState()
        ShowBarsAtContentTop(listState)
        LazyColumn(modifier = Modifier.fillMaxWidth(), state = listState, contentPadding = padding) {
            item {
                Text(
                    text = stringResource(R.string.home_placeholder),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                )
            }
            items(uiState.rows, key = { it.id }) { row ->
                SampleRowItem(row, onRemove = { onRemoveRow(row.id) })
            }
        }
    }
}

@Composable
private fun SampleRowItem(
    row: SampleRow,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.home_sample_row, row.id), style = MaterialTheme.typography.titleMedium)
            PillRow(row.statuses.map { it.toPillSpec(row.id) })
        }
        DenzIconButton(
            icon = DenzIcons.Delete.drawable,
            label = stringResource(R.string.home_remove_row, row.id),
            onClick = onRemove,
        )
    }
}
