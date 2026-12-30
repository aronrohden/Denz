package dk.rohden.denz.home.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R

@Composable
fun WorkoutEntryRoute(
    viewModel: WorkoutEntryViewModel,
    onOpenWorkout: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val openWorkout by rememberUpdatedState(onOpenWorkout)
    LaunchedEffect(state.startedWorkoutId) {
        state.startedWorkoutId?.let {
            viewModel.startedWorkoutOpened()
            openWorkout(it)
        }
    }
    WorkoutEntryCard(state, onStartEmpty = viewModel::startEmpty, onResume = onOpenWorkout, modifier = modifier)
}

/** Home's way into a workout until `home-current` replaces it. */
@Composable
fun WorkoutEntryCard(
    state: WorkoutEntryUiState,
    onStartEmpty: () -> Unit,
    onResume: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!state.loaded) return
    val padded = modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)
    val resume = state.resume
    if (resume == null) {
        Button(onClick = onStartEmpty, modifier = padded) { Text(stringResource(R.string.workout_start_empty)) }
    } else {
        val what =
            resume.currentExercise?.let { stringResource(R.string.workout_name_and_exercise, resume.name, it) }
                ?: resume.name
        Button(onClick = { onResume(resume.id) }, modifier = padded) {
            Text(stringResource(R.string.workout_resume, what))
        }
    }
}
