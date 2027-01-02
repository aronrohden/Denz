package dk.rohden.denz.progress.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.core.layout.WindowSizeClass
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.ExtraOverDetail
import dk.rohden.denz.designsystem.MultiSelectSheet
import dk.rohden.denz.designsystem.NoMatches
import dk.rohden.denz.designsystem.SearchField
import dk.rohden.denz.designsystem.SelectOption
import dk.rohden.denz.designsystem.ShowBarsAtContentTop
import dk.rohden.denz.designsystem.cappedContentWidth
import dk.rohden.denz.domain.exercise.capSearchText
import dk.rohden.denz.domain.records.RecordKey

const val ALL_EXERCISES_LIST_TAG = "all_exercises_list"

private val Gutter = 24.dp
private const val LIST_SHARE = 0.4f

@Composable
fun AllExercisesRoute(
    viewModel: AllExercisesViewModel,
    trend: @Composable (RecordKey) -> TrendViewModel,
    onNavigateUp: () -> Unit,
    onOpenLog: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    AllExercisesScreen(
        state = state,
        onQueryChange = viewModel::onQueryChange,
        onFiltersChange = viewModel::onFiltersChange,
        onSelect = viewModel::select,
        onNavigateUp = onNavigateUp,
        trendScreen = { key, onBack -> TrendRoute(trend(key), onBack, onOpenLog) },
        trendPane = { key, padding -> TrendBeside(trend(key), onOpenLog, padding) },
        modifier = modifier,
    )
}

/**
 * Every exercise with a history, with search and filters above the list. From 840 dp the selected trend is beside it;
 * narrower, it opens over the list as its own screen.
 */
@Composable
internal fun AllExercisesScreen(
    state: AllExercisesUiState,
    onQueryChange: (String) -> Unit,
    onFiltersChange: (HistoryFilters) -> Unit,
    onSelect: (RecordKey?) -> Unit,
    onNavigateUp: () -> Unit,
    trendScreen: @Composable (RecordKey, onBack: () -> Unit) -> Unit,
    trendPane: @Composable (RecordKey, PaddingValues) -> Unit,
    modifier: Modifier = Modifier,
) {
    val wide =
        currentWindowAdaptiveInfoV2()
            .windowSizeClass
            .isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND)
    // The field shows what is typed at once; the list follows.
    var query by rememberSaveable { mutableStateOf(state.query) }
    // Kept above both layouts, so that resizing leaves the list where it is.
    val listState = rememberLazyListState()
    StartAtTopOfNewResult(state, listState)
    val search = { text: String ->
        query = text
        onQueryChange(text)
    }
    val list: @Composable (PaddingValues, Modifier) -> Unit = { padding, listModifier ->
        HistoryList(state, query, search, onFiltersChange, onSelect, listState, wide, padding, listModifier)
    }
    val title = stringResource(R.string.progress_all_exercises)
    if (wide) {
        DenzScaffold(title = title, modifier = modifier, navigationIcon = { NavigateUp(onNavigateUp) }) { padding ->
            ListBesideTrend(state.selected, padding, list, trendPane)
        }
    } else {
        ExtraOverDetail(state.selected, onClose = { onSelect(null) }, modifier = modifier) { shown ->
            if (shown != null) {
                trendScreen(shown) { onSelect(null) }
            } else {
                DenzScaffold(title = title, navigationIcon = { NavigateUp(onNavigateUp) }) { padding ->
                    list(padding, Modifier.fillMaxSize())
                }
            }
        }
    }
}

@Composable
private fun ListBesideTrend(
    selected: RecordKey?,
    padding: PaddingValues,
    list: @Composable (PaddingValues, Modifier) -> Unit,
    trendPane: @Composable (RecordKey, PaddingValues) -> Unit,
    modifier: Modifier = Modifier,
) {
    val direction = LocalLayoutDirection.current
    Row(
        modifier
            .fillMaxSize()
            .padding(
                start = padding.calculateStartPadding(direction),
                end = padding.calculateEndPadding(direction),
            ),
    ) {
        val vertical =
            PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding())
        list(vertical, Modifier.weight(LIST_SHARE).fillMaxHeight())
        VerticalDivider(Modifier.padding(vertical))
        val beside = Modifier.weight(1f - LIST_SHARE).fillMaxHeight()
        if (selected == null) {
            Text(
                stringResource(R.string.progress_select_exercise),
                modifier = beside.padding(vertical).padding(Gutter),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        } else {
            Column(beside) { trendPane(selected, vertical) }
        }
    }
}

@Composable
private fun TrendBeside(
    viewModel: TrendViewModel,
    onOpenLog: (String) -> Unit,
    padding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    Column(modifier.padding(top = padding.calculateTopPadding())) {
        val name = state.name ?: if (state.loaded) stringResource(R.string.progress_unknown_exercise) else ""
        Text(
            name,
            Modifier.padding(horizontal = Gutter, vertical = 8.dp).semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        TrendDetailPane(
            state,
            viewModel::selectMetric,
            viewModel::selectRange,
            onOpenLog,
            PaddingValues(bottom = padding.calculateBottomPadding()),
        )
    }
}

@Composable
private fun HistoryList(
    state: AllExercisesUiState,
    query: String,
    onQueryChange: (String) -> Unit,
    onFiltersChange: (HistoryFilters) -> Unit,
    onSelect: (RecordKey) -> Unit,
    listState: LazyListState,
    marksSelection: Boolean,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    ShowBarsAtContentTop(listState)
    Column(
        modifier
            .padding(top = contentPadding.calculateTopPadding())
            .consumeWindowInsets(contentPadding)
            .imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SearchField(query, onQueryChange = { onQueryChange(capSearchText(it)) }, Modifier.cappedContentWidth())
        HistoryFilterChips(state, onFiltersChange, Modifier.cappedContentWidth())
        when {
            state.noMatches -> {
                NoMatches(
                    onClear = {
                        onQueryChange("")
                        onFiltersChange(HistoryFilters())
                    },
                )
            }

            state.noHistory -> {
                Text(
                    stringResource(R.string.progress_trends_empty),
                    Modifier.padding(Gutter),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }

            // Not composed before the rows are there, so that a restored scroll position is not lost.
            state.loaded -> {
                LazyColumn(
                    Modifier.weight(1f).cappedContentWidth().testTag(ALL_EXERCISES_LIST_TAG),
                    state = listState,
                    contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding()),
                ) {
                    items(state.rows, key = { it.key.toString() }, contentType = { "exercise" }) { row ->
                        HistoryListRow(row, row.key == state.selected && marksSelection, marksSelection, onSelect)
                    }
                }
            }
        }
    }
}

// Another result is read from its start. Only once its rows are here, or the list would keep its first row in place.
@Composable
private fun StartAtTopOfNewResult(
    state: AllExercisesUiState,
    listState: LazyListState,
) {
    val result = state.query to state.filters
    var shownResult by rememberSaveable { mutableStateOf<String?>(null) }
    SideEffect {
        if (state.loaded && shownResult != result.toString()) {
            if (shownResult != null) listState.requestScrollToItem(0)
            shownResult = result.toString()
        }
    }
}

@Composable
private fun HistoryListRow(
    row: HistoryRow,
    selected: Boolean,
    selectable: Boolean,
    onSelect: (RecordKey) -> Unit,
    modifier: Modifier = Modifier,
) {
    val open = stringResource(R.string.progress_open_trend)
    val action =
        if (selectable) {
            Modifier.selectable(selected, role = Role.Button) { onSelect(row.key) }
        } else {
            Modifier.clickable(onClickLabel = open, role = Role.Button) { onSelect(row.key) }
        }
    val background =
        if (selected) Modifier.background(MaterialTheme.colorScheme.primaryContainer) else Modifier
    val color =
        if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    Column(
        modifier
            .fillMaxWidth()
            .then(background)
            .then(action)
            .heightIn(min = 48.dp)
            .padding(horizontal = Gutter, vertical = 12.dp),
    ) {
        Text(
            row.name ?: stringResource(R.string.progress_unknown_exercise),
            style = MaterialTheme.typography.titleMedium,
            color = color,
        )
        row.alsoKnownAs?.let {
            Text(
                stringResource(R.string.exercise_also_known_as, it),
                style = MaterialTheme.typography.bodyMedium,
                color = color,
            )
        }
        Text(
            stringResource(R.string.progress_last_trained, regionalDate(row.lastTrained)),
            style = MaterialTheme.typography.bodyMedium,
            color = color,
        )
    }
}

private enum class HistoryFilterKind { MUSCLE, EQUIPMENT }

@Composable
private fun HistoryFilterChips(
    state: AllExercisesUiState,
    onFiltersChange: (HistoryFilters) -> Unit,
    modifier: Modifier = Modifier,
) {
    var choosing by rememberSaveable { mutableStateOf<HistoryFilterKind?>(null) }
    val filters = state.filters
    Row(
        modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HistoryFilterChip(R.string.exercise_filter_muscle, filters.muscleIds.size) {
            choosing = HistoryFilterKind.MUSCLE
        }
        HistoryFilterChip(R.string.exercise_filter_equipment, filters.equipmentIds.size) {
            choosing = HistoryFilterKind.EQUIPMENT
        }
        if (filters.active) {
            TextButton(onClick = { onFiltersChange(HistoryFilters()) }) {
                Text(stringResource(R.string.exercise_filter_clear))
            }
        }
    }
    when (choosing) {
        HistoryFilterKind.MUSCLE -> {
            HistoryFilterSheet(
                stringResource(R.string.exercise_filter_muscle_title),
                state.muscleChoices,
                filters.muscleIds,
                onChange = { onFiltersChange(filters.copy(muscleIds = it)) },
                onDismiss = { choosing = null },
            )
        }

        HistoryFilterKind.EQUIPMENT -> {
            HistoryFilterSheet(
                stringResource(R.string.exercise_filter_equipment_title),
                state.equipmentChoices,
                filters.equipmentIds,
                onChange = { onFiltersChange(filters.copy(equipmentIds = it)) },
                onDismiss = { choosing = null },
            )
        }

        null -> {}
    }
}

@Composable
private fun HistoryFilterChip(
    label: Int,
    count: Int,
    onClick: () -> Unit,
) {
    val text = stringResource(label)
    FilterChip(
        selected = count > 0,
        onClick = onClick,
        label = { Text(if (count > 0) stringResource(R.string.exercise_filter_count, text, count) else text) },
    )
}

@Composable
private fun HistoryFilterSheet(
    title: String,
    options: List<SelectOption>,
    selected: Set<String>,
    onChange: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    MultiSelectSheet(
        title = title,
        searchLabel = stringResource(R.string.exercise_filter_search_label),
        options = options,
        selected = selected,
        onToggle = { onChange(if (it in selected) selected - it else selected + it) },
        onDismiss = onDismiss,
    )
}
