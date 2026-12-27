package dk.rohden.denz.exercises.ui

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.HandOverSharedFile
import dk.rohden.denz.designsystem.NameTooltip
import dk.rohden.denz.designsystem.PillRow
import dk.rohden.denz.designsystem.ShowBarsAtContentTop
import dk.rohden.denz.designsystem.cappedContentWidth
import dk.rohden.denz.designsystem.denzIcon
import dk.rohden.denz.domain.exercise.capSearchText

const val EXERCISES_LIST_TAG = "exercises_list"

/** The menu of the rows: which one is open is kept by whoever knows what the exercise allows. */
@Immutable
data class RowMenu(
    val onOpen: (String) -> Unit = {},
    val onDismiss: () -> Unit = {},
    val callbacks: ItemCallbacks = ItemCallbacks(),
)

@Composable
fun ExercisesRoute(
    viewModel: ExercisesViewModel,
    contentPadding: PaddingValues,
    onOpen: (String) -> Unit,
    onShare: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    HandOverSharedFile(uiState.sharedFile, onShare, viewModel::onShared)
    ExercisesTab(
        uiState = uiState,
        onQueryChange = viewModel::onQueryChange,
        onFiltersChange = viewModel::onFiltersChange,
        contentPadding = contentPadding,
        modifier = modifier,
        onOpen = onOpen,
        rowMenu = RowMenu(viewModel::openActions, viewModel::closeActions, viewModel.callbacks),
        onShowDefaults = viewModel::showDefaultExercises,
    )
}

/** The exercise library: search and filters stay above the list. */
@Composable
fun ExercisesTab(
    uiState: ExercisesUiState,
    onQueryChange: (String) -> Unit,
    onFiltersChange: (ExerciseFilters) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    onOpen: (String) -> Unit = {},
    rowMenu: RowMenu = RowMenu(),
    onShowDefaults: () -> Unit = {},
) {
    // The field shows what is typed at once; the list follows.
    var query by rememberSaveable { mutableStateOf(uiState.query) }
    val listState = rememberLazyListState()
    ShowBarsAtContentTop(listState)

    StartAtTopOfNewResult(uiState, listState)

    fun search(text: String) {
        query = text
        onQueryChange(text)
    }
    Column(
        modifier.fillMaxSize().consumeWindowInsets(contentPadding).imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SearchField(query, onQueryChange = { search(capSearchText(it)) }, Modifier.cappedContentWidth())
        ExerciseFilterChips(uiState, onFiltersChange, Modifier.cappedContentWidth())
        if (uiState.defaultsHidden) DefaultsHiddenNote(onShowDefaults, Modifier.cappedContentWidth())
        if (uiState.noMatches) {
            NoMatches(
                onClear = {
                    search("")
                    onFiltersChange(ExerciseFilters())
                },
            )
        } else if (uiState.loaded) {
            // Not composed before the rows are there, so that a restored scroll position is not lost.
            ExerciseList(
                uiState,
                listState,
                contentPadding,
                onOpen,
                rowMenu,
                Modifier.weight(1f).cappedContentWidth(),
            )
        }
    }
}

@Composable
internal fun DefaultsHiddenNote(
    onShow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = stringResource(R.string.exercise_defaults_hidden),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onShow) { Text(stringResource(R.string.exercise_defaults_show)) }
    }
}

// Another result is read from its start. Only once its rows are here, or the list would keep its first row in place.
@Composable
internal fun StartAtTopOfNewResult(
    uiState: ExercisesUiState,
    listState: LazyListState,
) {
    val result = Triple(uiState.query, uiState.filters, uiState.defaultsHidden)
    var shownResult by remember { mutableStateOf<Any?>(null) }
    SideEffect {
        if (uiState.loaded && shownResult != result) {
            if (shownResult != null) listState.requestScrollToItem(0)
            shownResult = result
        }
    }
}

@Composable
internal fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier.padding(horizontal = 16.dp),
        label = { Text(stringResource(R.string.exercise_search_label)) },
        leadingIcon = { Icon(painterResource(DenzIcons.Search.drawable), contentDescription = null) },
        trailingIcon =
            if (query.isEmpty()) {
                null
            } else {
                {
                    DenzIconButton(
                        icon = DenzIcons.Close.drawable,
                        label = stringResource(R.string.exercise_search_clear),
                        onClick = { onQueryChange("") },
                    )
                }
            },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
    )
}

@Composable
internal fun NoMatches(
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.exercise_no_matches),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        TextButton(onClick = onClear) { Text(stringResource(R.string.exercise_no_matches_clear)) }
    }
}

@Composable
private fun ExerciseList(
    uiState: ExercisesUiState,
    state: LazyListState,
    contentPadding: PaddingValues,
    onOpen: (String) -> Unit,
    rowMenu: RowMenu,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.testTag(EXERCISES_LIST_TAG),
        state = state,
        contentPadding = contentPadding,
    ) {
        items(uiState.rows, key = ExerciseRow::id, contentType = { "exercise" }) { row ->
            val target = uiState.actionsFor?.takeIf { it.exerciseId == row.id }
            ExerciseListRow(
                row,
                onClick = { onOpen(row.id) },
                onLongClick = { rowMenu.onOpen(row.id) },
                trailing = {
                    RowActionsMenu(
                        name = row.name.full,
                        actions =
                            target?.let {
                                rowMenu.callbacks.rowActions(
                                    row.id,
                                    row.name.full,
                                    row.archived,
                                    used = !it.canDelete,
                                    shareable = !row.archived && !row.unsupported,
                                )
                            },
                        onOpen = { rowMenu.onOpen(row.id) },
                        onDismiss = rowMenu.onDismiss,
                    )
                },
            )
        }
    }
}

@Composable
internal fun ExerciseListRow(
    row: ExerciseRow,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val longClickLabel = onLongClick?.let { stringResource(R.string.item_actions, row.name.full) }
    Row(
        modifier.fillMaxWidth().padding(end = if (trailing == null) 0.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExerciseSummary(
            row,
            Modifier
                .weight(1f)
                .combinedClickable(
                    role = Role.Button,
                    onLongClickLabel = longClickLabel,
                    onLongClick = onLongClick,
                    onClick = onClick,
                ).padding(start = 12.dp, end = if (trailing == null) 24.dp else 8.dp, top = 12.dp, bottom = 12.dp),
        )
        trailing?.invoke()
    }
}

@Composable
private fun ExerciseSummary(
    row: ExerciseRow,
    modifier: Modifier = Modifier,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val iconName = stringResource(row.icon.labelResourceId)
        NameTooltip(iconName) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(row.icon.denzIcon.drawable),
                    contentDescription = iconName,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Column(Modifier.weight(1f)) {
            ExerciseTitle(row.name)
            row.alsoKnownAs?.let {
                Text(
                    text = stringResource(R.string.exercise_also_known_as, it),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            if (row.muscles.isNotEmpty()) {
                Text(
                    text = row.muscles.joinToString(", "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (row.equipment.isNotEmpty()) {
                Text(
                    text = row.equipment.joinToString(", "),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            val pills = exercisePills(row.incomplete, row.unsupported, row.archived)
            if (pills.isNotEmpty()) PillRow(pills)
        }
    }
}
