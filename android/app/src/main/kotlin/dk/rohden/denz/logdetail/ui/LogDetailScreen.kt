package dk.rohden.denz.logdetail.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.AutoFinishNote
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.PinnedActionBar
import dk.rohden.denz.designsystem.SetStatusIcon
import dk.rohden.denz.designsystem.setValuesText
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.units.UnitDefaults

@Composable
fun LogDetailRoute(
    viewModel: LogDetailViewModel,
    onNavigateUp: () -> Unit,
    onActive: (String) -> Unit,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val leave by rememberUpdatedState(onNavigateUp)
    val openWorkout by rememberUpdatedState(onActive)
    LaunchedEffect(state.gone, state.activeId) {
        state.activeId?.let(openWorkout) ?: if (state.gone) leave() else Unit
    }
    LogDetailScreen(
        state = state,
        onNavigateUp = onNavigateUp,
        exerciseTitle = exerciseTitle,
        modifier = modifier,
        onContinueHere = viewModel::continueHere,
        onDismissReview = viewModel::dismissReview,
    )
}

@Composable
fun LogDetailScreen(
    state: LogDetailUiState,
    onNavigateUp: () -> Unit,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
    modifier: Modifier = Modifier,
    onContinueHere: () -> Unit = {},
    onDismissReview: () -> Unit = {},
) {
    DenzScaffold(
        title = state.name,
        modifier = modifier,
        navigationIcon = {
            DenzIconButton(
                icon = DenzIcons.NavigateUp.drawable,
                label = stringResource(R.string.action_navigate_up),
                onClick = onNavigateUp,
            )
        },
        pinnedActions = {
            if (state.canContinue) {
                PinnedActionBar {
                    Button(onClick = onContinueHere, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                        Text(stringResource(R.string.workout_continue_here))
                    }
                }
            }
        },
    ) { padding ->
        LazyColumn(modifier = Modifier.fillMaxWidth(), contentPadding = padding) {
            if (state.inProgress) {
                item(key = "in-progress") {
                    Text(
                        text = stringResource(R.string.workout_in_progress),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                    )
                }
            }
            state.skippedByAutoFinish?.let { skipped ->
                item(key = "review") {
                    AutoFinishNote(skipped, onDismissReview, Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
                }
            }
            state.gymName?.let { gym ->
                item(key = "gym") {
                    Text(
                        text = stringResource(R.string.workout_training_at, gym),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 24.dp),
                    )
                }
            }
            state.note?.let { note ->
                item(key = "note") {
                    LogNote(R.string.workout_note, note, Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
                }
            }
            items(state.exercises, key = { it.id }) { exercise -> LogExercise(exercise, state.units, exerciseTitle) }
        }
    }
}

@Composable
private fun LogExercise(
    exercise: LogExerciseModel,
    units: UnitDefaults,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)) {
        Column(Modifier.semantics { heading() }) {
            exercise.name?.let { exerciseTitle(it) }
                ?: Text(stringResource(R.string.workout_exercise_missing), style = MaterialTheme.typography.titleMedium)
        }
        exercise.planNote?.let { LogNote(R.string.workout_plan_note, it) }
        exercise.note?.let { LogNote(R.string.workout_exercise_note, it) }
        exercise.sets.forEach { set ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SetStatusIcon(set.status, Modifier.size(24.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text =
                            set.number?.let { stringResource(R.string.workout_set_number, it) }
                                ?: stringResource(R.string.workout_warmup),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    val values = setValuesText(set.values, units, exercise.assisted)
                    if (values.isNotEmpty()) Text(values, style = MaterialTheme.typography.bodyLarge)
                    set.note?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                }
            }
        }
    }
}

@Composable
private fun LogNote(
    heading: Int,
    text: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Text(stringResource(heading), style = MaterialTheme.typography.labelMedium)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
