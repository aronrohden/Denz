package dk.rohden.denz.exercises.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import dk.rohden.denz.designsystem.FitnessMeaning
import dk.rohden.denz.designsystem.NameTooltip
import dk.rohden.denz.designsystem.PillDetail
import dk.rohden.denz.designsystem.PillRow
import dk.rohden.denz.designsystem.PillSpec
import dk.rohden.denz.designsystem.ShowBarsAtContentTop
import dk.rohden.denz.designsystem.cappedContentWidth
import dk.rohden.denz.domain.exercise.capSearchText

const val EXERCISES_LIST_TAG = "exercises_list"

@Composable
fun ExercisesRoute(
    viewModel: ExercisesViewModel,
    contentPadding: PaddingValues,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    ExercisesTab(uiState, viewModel::onQueryChange, viewModel::onFiltersChange, contentPadding, modifier, onOpen)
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
) {
    // The field shows what is typed at once; the list follows.
    var query by rememberSaveable { mutableStateOf(uiState.query) }
    val listState = rememberLazyListState()
    ShowBarsAtContentTop(listState)

    // Another result is read from its start.
    fun search(text: String) {
        query = text
        listState.requestScrollToItem(0)
        onQueryChange(text)
    }

    fun filter(filters: ExerciseFilters) {
        listState.requestScrollToItem(0)
        onFiltersChange(filters)
    }
    Column(
        modifier.fillMaxSize().consumeWindowInsets(contentPadding).imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SearchField(query, onQueryChange = { search(capSearchText(it)) }, Modifier.cappedContentWidth())
        ExerciseFilterChips(uiState, ::filter, Modifier.cappedContentWidth())
        if (uiState.noMatches) {
            NoMatches(
                onClear = {
                    search("")
                    filter(ExerciseFilters())
                },
            )
        } else if (uiState.loaded) {
            // Not composed before the rows are there, so that a restored scroll position is not lost.
            ExerciseList(uiState.rows, listState, contentPadding, onOpen, Modifier.weight(1f).cappedContentWidth())
        }
    }
}

@Composable
private fun SearchField(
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
private fun NoMatches(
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
    rows: List<ExerciseRow>,
    state: LazyListState,
    contentPadding: PaddingValues,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.testTag(EXERCISES_LIST_TAG),
        state = state,
        contentPadding = contentPadding,
    ) {
        items(rows, key = ExerciseRow::id, contentType = { "exercise" }) { row ->
            ExerciseListRow(row, onClick = { onOpen(row.id) })
        }
    }
}

@Composable
private fun ExerciseListRow(
    row: ExerciseRow,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 12.dp, end = 24.dp, top = 12.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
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
            val pills = row.pills()
            if (pills.isNotEmpty()) PillRow(pills)
        }
    }
}

@Composable
private fun ExerciseRow.pills(): List<PillSpec> =
    listOfNotNull(
        if (incomplete) {
            pill(
                FitnessMeaning.Missed,
                DenzIcons.Warning,
                R.string.exercise_incomplete,
                R.string.exercise_incomplete_reason,
            )
        } else {
            null
        },
        if (unsupported) {
            pill(
                FitnessMeaning.Missed,
                DenzIcons.UpdateNeeded,
                R.string.exercise_unsupported,
                R.string.exercise_unsupported_reason,
            )
        } else {
            null
        },
        if (archived) {
            pill(
                FitnessMeaning.ProgressOnTrack,
                DenzIcons.Archived,
                R.string.exercise_archived,
                R.string.exercise_archived_reason,
            )
        } else {
            null
        },
    )

@Composable
private fun pill(
    meaning: FitnessMeaning,
    icon: DenzIcons,
    @StringRes name: Int,
    @StringRes reason: Int,
): PillSpec {
    val label = stringResource(name)
    return PillSpec(meaning, icon, label, PillDetail(label, stringResource(reason)), text = label)
}
