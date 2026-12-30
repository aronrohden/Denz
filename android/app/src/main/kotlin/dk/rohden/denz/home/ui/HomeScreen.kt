package dk.rohden.denz.home.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.data.user.DisplayNameResult
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.DistanceUnitChoice
import dk.rohden.denz.designsystem.NameEditorSheet
import dk.rohden.denz.designsystem.PillRow
import dk.rohden.denz.designsystem.PinnedActionBar
import dk.rohden.denz.designsystem.ShowBarsAtContentTop
import dk.rohden.denz.designsystem.TopBarAction
import dk.rohden.denz.designsystem.WeightUnitChoice
import dk.rohden.denz.designsystem.theme.DenzMotion
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit

@Composable
fun HomeScreen(
    uiState: HomeUiState,
    onRemoveRow: (Int) -> Unit,
    onRestoreRows: () -> Unit,
    onUndo: (Long) -> Unit,
    onUndoPromptDismiss: (Long) -> Unit,
    welcomeActions: WelcomeActions,
    modifier: Modifier = Modifier,
    workoutEntry: (@Composable () -> Unit)? = null,
) {
    var welcomeSheetOpen by rememberSaveable { mutableStateOf(false) }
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
        val cardVisible = uiState.welcome.cardVisible
        // The welcome card goes above the workout entry and the placeholder.
        RevealWelcomeCardAtTop(listState, cardVisible, itemsBelow = if (workoutEntry != null) 2 else 1)
        LazyColumn(modifier = Modifier.fillMaxWidth(), state = listState, contentPadding = padding) {
            if (cardVisible) {
                item(key = WELCOME_CARD_KEY) {
                    WelcomeCard(
                        onSet = { welcomeSheetOpen = true },
                        onLater = welcomeActions.onHandled,
                        modifier =
                            Modifier.animateItem(
                                fadeInSpec = DenzMotion.ComponentFloat,
                                fadeOutSpec = DenzMotion.ComponentFloat,
                            ),
                    )
                }
            }
            if (workoutEntry != null) item(key = WORKOUT_ENTRY_KEY) { workoutEntry() }
            item(key = PLACEHOLDER_KEY) { HomePlaceholder() }
            items(uiState.rows, key = { it.id }) { row ->
                SampleRowItem(row, onRemove = { onRemoveRow(row.id) })
            }
        }
        if (welcomeSheetOpen) {
            WelcomeSheet(
                welcome = uiState.welcome,
                actions = welcomeActions,
                onClose = {
                    welcomeSheetOpen = false
                    welcomeActions.onHandled()
                },
            )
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

@Composable
private fun HomePlaceholder() {
    Text(
        text = stringResource(R.string.home_placeholder),
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
    )
}

// LazyColumn stays anchored on the placeholder's key, so a card inserted above it would sit off-screen.
@Composable
private fun RevealWelcomeCardAtTop(
    listState: LazyListState,
    cardVisible: Boolean,
    itemsBelow: Int,
) {
    LaunchedEffect(cardVisible) {
        if (cardVisible && listState.firstVisibleItemScrollOffset == 0 &&
            listState.firstVisibleItemIndex <= itemsBelow
        ) {
            listState.scrollToItem(0)
        }
    }
}

@Immutable
class WelcomeActions(
    val onNameChange: (String) -> DisplayNameResult,
    val onWeightUnitSelect: (WeightUnit) -> Unit,
    val onDistanceUnitSelect: (DistanceUnit) -> Unit,
    val onHandled: () -> Unit,
)

@Composable
private fun WelcomeCard(
    onSet: () -> Unit,
    onLater: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val setDescription = stringResource(R.string.home_welcome_set_description)
    val laterDescription = stringResource(R.string.home_welcome_later_description)
    Card(modifier = modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                text = stringResource(R.string.home_welcome_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onLater, modifier = Modifier.semantics { contentDescription = laterDescription }) {
                    Text(stringResource(R.string.home_welcome_later))
                }
                Button(onClick = onSet, modifier = Modifier.semantics { contentDescription = setDescription }) {
                    Text(stringResource(R.string.home_welcome_set))
                }
            }
        }
    }
}

@Composable
private fun WelcomeSheet(
    welcome: WelcomeUiState,
    actions: WelcomeActions,
    onClose: () -> Unit,
) {
    NameEditorSheet(
        title = stringResource(R.string.home_welcome_sheet_title),
        initialName = welcome.displayName.orEmpty(),
        onNameChange = actions.onNameChange,
        onDismiss = onClose,
    ) {
        WeightUnitChoice(
            title = stringResource(R.string.settings_weight_unit),
            selectedUnit = welcome.weightUnit,
            onSelect = actions.onWeightUnitSelect,
            stackWhenNarrow = true,
        )
        DistanceUnitChoice(
            title = stringResource(R.string.settings_distance_unit),
            selectedUnit = welcome.distanceUnit,
            onSelect = actions.onDistanceUnitSelect,
            stackWhenNarrow = true,
        )
    }
}

private const val WELCOME_CARD_KEY = "welcome_card"
private const val WORKOUT_ENTRY_KEY = "workout_entry"
private const val PLACEHOLDER_KEY = "placeholder"
