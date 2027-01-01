package dk.rohden.denz.workout.ui

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.theme.withTabularFigures
import kotlinx.coroutines.delay

const val MINI_WORKOUT_BAR_TAG = "mini_workout_bar"

private const val TICK_MILLIS = 1_000L

/** The mini bar of the active workout, and nothing while there is none. */
@Composable
fun MiniWorkoutBarRoute(
    viewModel: MiniBarViewModel,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    state?.let { workout ->
        MiniWorkoutBar(
            state = workout,
            elapsedSeconds = viewModel::elapsedSeconds,
            onOpen = { onOpen(workout.workoutId) },
            modifier = modifier,
            cooldown = { workout.rest?.let { RestSlot(it, viewModel::restMillisLeft) } },
        )
    }
}

/** [cooldown] is where the countdown of a rest goes. */
@Composable
fun MiniWorkoutBar(
    state: MiniBarUiState,
    elapsedSeconds: (Long) -> Long,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    cooldown: @Composable () -> Unit = {},
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = modifier.fillMaxWidth()) {
        Row(
            modifier =
                Modifier
                    // The colour reaches under the system bar, what can be tapped does not.
                    .navigationBarsPadding()
                    .testTag(MINI_WORKOUT_BAR_TAG)
                    .clickable(onClickLabel = stringResource(R.string.workout_open), onClick = onOpen)
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 24.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(state.name, style = MaterialTheme.typography.titleSmall)
                state.exercise?.let { Text(exerciseText(it), style = MaterialTheme.typography.bodyMedium) }
            }
            cooldown()
            ElapsedTime(state.startedAtMillis, elapsedSeconds)
        }
    }
}

@Composable
private fun exerciseText(exercise: MiniBarExercise): String {
    val name = exercise.name ?: stringResource(R.string.workout_exercise_missing)
    return exercise.setNumber
        ?.let { stringResource(R.string.workout_mini_progress, name, it, exercise.workingSets) }
        ?: stringResource(R.string.workout_name_and_exercise, name, stringResource(R.string.workout_warmup))
}

/** Its own scope, so that the passing seconds recompose only this text. */
@Composable
private fun ElapsedTime(
    startedAtMillis: Long,
    elapsedSeconds: (Long) -> Long,
) {
    val read by rememberUpdatedState(elapsedSeconds)
    var seconds by remember(startedAtMillis) { mutableLongStateOf(elapsedSeconds(startedAtMillis)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(startedAtMillis, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                seconds = read(startedAtMillis)
                delay(TICK_MILLIS)
            }
        }
    }
    Text(DateUtils.formatElapsedTime(seconds), style = MaterialTheme.typography.titleSmall.withTabularFigures())
}
