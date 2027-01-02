package dk.rohden.denz.home.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.ProgressStrip
import dk.rohden.denz.designsystem.progressSummary

const val ACTIVE_WORKOUT_CARD_TAG = "home_active_workout"

private const val NAME_LINES = 3

@Composable
internal fun ActiveWorkoutCard(
    workout: ActiveWorkoutModel,
    actions: HomeWorkoutActions,
    modifier: Modifier = Modifier,
) {
    val open = { actions.onOpenWorkout(workout.workoutId) }
    Card(
        onClick = open,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 12.dp)
                .testTag(ACTIVE_WORKOUT_CARD_TAG),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = workout.name,
                style = MaterialTheme.typography.headlineMedium,
                maxLines = NAME_LINES,
                overflow = TextOverflow.Ellipsis,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                ElapsedText(workout.startedAt, actions.elapsedMillis)
                workout.rest?.let { RestCountdown(it, actions.restMillisLeft) }
            }
            // The status colours are made for the surface, and some are too faint on the card's own colour.
            if (workout.statuses.isNotEmpty()) {
                Surface(shape = MaterialTheme.shapes.small) {
                    ProgressStrip(workout.statuses, progressSummary(workout.statuses, workout.exercise?.name))
                }
            }
            Text(exerciseText(workout), style = MaterialTheme.typography.titleLarge)
            Button(onClick = open, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.home_active_resume))
            }
        }
    }
}

@Composable
private fun exerciseText(workout: ActiveWorkoutModel): String {
    val exercise =
        workout.exercise
            ?: return stringResource(
                if (workout.statuses.isEmpty()) R.string.home_card_no_exercises else R.string.home_active_all_done,
            )
    val name = exercise.name ?: stringResource(R.string.workout_exercise_missing)
    return exercise.setNumber
        ?.let { stringResource(R.string.home_active_set, name, it, exercise.workingSets) }
        ?: stringResource(R.string.workout_name_and_exercise, name, stringResource(R.string.workout_warmup))
}
