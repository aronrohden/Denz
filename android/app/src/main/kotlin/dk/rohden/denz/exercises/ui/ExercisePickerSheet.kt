package dk.rohden.denz.exercises.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzBottomSheet
import dk.rohden.denz.designsystem.NoMatches
import dk.rohden.denz.designsystem.SearchField
import dk.rohden.denz.domain.exercise.capSearchText

/**
 * Picks an exercise together with its equipment, for the screens that need one. [onNewExercise] opens the editor with
 * what was searched for as the movement; the new exercise is handed to [ExercisePickerViewModel.onCreated].
 */
@Composable
fun ExercisePickerSheet(
    viewModel: ExercisePickerViewModel,
    onPick: (ExerciseChoice) -> Unit,
    onNewExercise: (movement: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val choice by viewModel.choice.collectAsStateWithLifecycle()
    val pick by rememberUpdatedState { chosen: ExerciseChoice ->
        viewModel.onClosed()
        onPick(chosen)
    }
    LaunchedEffect(choice) { choice?.let(pick) }
    DenzBottomSheet(
        onDismiss = {
            viewModel.onClosed()
            onDismiss()
        },
    ) {
        PickerContent(
            uiState = uiState,
            onQueryChange = viewModel::onQueryChange,
            onFiltersChange = viewModel::onFiltersChange,
            onPick = pick,
            onNewExercise = onNewExercise,
            onShowDefaults = viewModel::showDefaultExercises,
        )
    }
}

@Composable
private fun PickerContent(
    uiState: ExercisesUiState,
    onQueryChange: (String) -> Unit,
    onFiltersChange: (ExerciseFilters) -> Unit,
    onPick: (ExerciseChoice) -> Unit,
    onNewExercise: (String?) -> Unit,
    onShowDefaults: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf(uiState.query) }
    val search = { text: String ->
        query = text
        onQueryChange(text)
    }
    val listState = rememberLazyListState()
    StartAtTopOfNewResult(uiState, listState)
    Column(Modifier.fillMaxWidth().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = stringResource(R.string.exercise_picker_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 24.dp).semantics { heading() },
        )
        SearchField(query, onQueryChange = { search(capSearchText(it)) }, Modifier.fillMaxWidth())
        ExerciseFilterChips(uiState, onFiltersChange, Modifier.fillMaxWidth(), offerArchived = false)
        if (uiState.defaultsHidden) DefaultsHiddenNote(onShowDefaults, Modifier.fillMaxWidth())
        if (uiState.noMatches) {
            NoMatches(
                onClear = {
                    search("")
                    onFiltersChange(ExerciseFilters())
                },
            )
        }
        LazyColumn(
            Modifier.weight(1f, fill = false),
            state = listState,
            contentPadding = PaddingValues(bottom = 8.dp),
        ) {
            items(uiState.rows, key = { it.optionId ?: it.id }) { row ->
                ExerciseListRow(row, onClick = { row.optionId?.let { onPick(ExerciseChoice(row.id, it)) } })
            }
        }
        Button(
            onClick = { onNewExercise(query.trim().ifEmpty { null }) },
            modifier = Modifier.padding(16.dp),
        ) {
            Text(stringResource(R.string.exercise_new))
        }
    }
}
