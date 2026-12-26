package dk.rohden.denz.exercises.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.MultiSelectSheet
import dk.rohden.denz.designsystem.SelectOption

const val EXERCISE_FILTERS_TAG = "exercise_filters"

private enum class FilterKind(
    @StringRes val label: Int,
    @StringRes val title: Int,
) {
    MUSCLE(R.string.exercise_filter_muscle, R.string.exercise_filter_muscle_title),
    EQUIPMENT(R.string.exercise_filter_equipment, R.string.exercise_filter_equipment_title),
    VARIATION(R.string.exercise_filter_variation, R.string.exercise_filter_variation_title),
}

@Composable
internal fun ExerciseFilterChips(
    uiState: ExercisesUiState,
    onFiltersChange: (ExerciseFilters) -> Unit,
    modifier: Modifier = Modifier,
    offerArchived: Boolean = true,
) {
    var choosing by rememberSaveable { mutableStateOf<FilterKind?>(null) }
    val filters = uiState.filters
    Row(
        modifier.testTag(EXERCISE_FILTERS_TAG).horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilterKind.entries.forEach { kind ->
            val count = filters.selected(kind).size
            val label = stringResource(kind.label)
            FilterChip(
                selected = count > 0,
                onClick = { choosing = kind },
                label = {
                    Text(if (count > 0) stringResource(R.string.exercise_filter_count, label, count) else label)
                },
            )
        }
        if (offerArchived) {
            FilterChip(
                selected = filters.showArchived,
                onClick = { onFiltersChange(filters.copy(showArchived = !filters.showArchived)) },
                label = { Text(stringResource(R.string.exercise_filter_archived)) },
            )
        }
        if (filters.active) {
            TextButton(onClick = { onFiltersChange(ExerciseFilters()) }) {
                Text(stringResource(R.string.exercise_filter_clear))
            }
        }
    }
    choosing?.let { kind ->
        val selected = filters.selected(kind)
        MultiSelectSheet(
            title = stringResource(kind.title),
            searchLabel = stringResource(R.string.exercise_filter_search_label),
            options = uiState.choices(kind),
            selected = selected,
            onToggle = { id ->
                onFiltersChange(filters.with(kind, if (id in selected) selected - id else selected + id))
            },
            onDismiss = { choosing = null },
        )
    }
}

private fun ExerciseFilters.selected(kind: FilterKind): Set<String> =
    when (kind) {
        FilterKind.MUSCLE -> muscleIds
        FilterKind.EQUIPMENT -> equipmentIds
        FilterKind.VARIATION -> variationIds
    }

private fun ExerciseFilters.with(
    kind: FilterKind,
    ids: Set<String>,
): ExerciseFilters =
    when (kind) {
        FilterKind.MUSCLE -> copy(muscleIds = ids)
        FilterKind.EQUIPMENT -> copy(equipmentIds = ids)
        FilterKind.VARIATION -> copy(variationIds = ids)
    }

private fun ExercisesUiState.choices(kind: FilterKind): List<SelectOption> =
    when (kind) {
        FilterKind.MUSCLE -> muscleChoices
        FilterKind.EQUIPMENT -> equipmentChoices
        FilterKind.VARIATION -> variationChoices
    }
