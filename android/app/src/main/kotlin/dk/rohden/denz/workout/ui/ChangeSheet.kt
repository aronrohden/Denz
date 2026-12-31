package dk.rohden.denz.workout.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzBottomSheet

/** What can be done with an exercise that cannot be done as planned. Each choice closes the sheet. */
@Composable
internal fun ChangeSheet(
    exercise: WorkoutExerciseModel,
    change: ChangeModel,
    gym: String?,
    callbacks: WorkoutCallbacks,
    onDismiss: () -> Unit,
) {
    val choose = { action: () -> Unit ->
        onDismiss()
        action()
    }
    DenzBottomSheet(onDismiss = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Heading(stringResource(R.string.workout_change_title))
            if (!change.canChange) {
                Text(
                    text = stringResource(R.string.workout_change_after_completed),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                )
            }
            if (change.equipment.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.workout_other_equipment),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).semantics { heading() },
                )
                change.equipment.forEach { choice ->
                    EquipmentRow(choice, gym) {
                        choose { callbacks.onSwitchOption(exercise.id, choice.optionId) }
                    }
                }
            }
            if (change.canChange) {
                ChangeRow(stringResource(R.string.workout_replace)) {
                    choose { callbacks.onReplaceExercise(exercise.id) }
                }
            }
            if (exercise.hasPending) {
                ChangeRow(stringResource(R.string.workout_skip_exercise)) {
                    choose { callbacks.onSkipExercise(exercise.id) }
                }
            }
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).semantics { heading() },
    )
}

@Composable
private fun ChangeRow(
    text: String,
    onClick: () -> Unit,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge,
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onClick)
                .heightIn(min = 48.dp)
                .padding(horizontal = 24.dp, vertical = 12.dp),
    )
}

@Composable
private fun EquipmentRow(
    choice: EquipmentChoice,
    gym: String?,
    onClick: () -> Unit,
) {
    val availability =
        if (choice.available) {
            stringResource(R.string.workout_equipment_available)
        } else {
            stringResource(R.string.workout_equipment_unavailable, gym.orEmpty())
        }
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 24.dp, vertical = 8.dp),
    ) {
        Text(choice.equipment, style = MaterialTheme.typography.bodyLarge)
        Text(
            text = availability,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
