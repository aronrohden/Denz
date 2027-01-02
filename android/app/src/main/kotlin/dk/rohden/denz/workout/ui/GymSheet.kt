package dk.rohden.denz.workout.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzBottomSheet
import dk.rohden.denz.records.ui.UpdatingRecordsPill

/** "Training at: <gym>", which opens the choice of gym. */
@Composable
internal fun GymChip(
    gym: WorkoutGymModel,
    onChoose: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    val name = gym.name ?: stringResource(R.string.gym_everything_available)
    AssistChip(
        onClick = { choosing = true },
        label = { Text(stringResource(R.string.workout_training_at, name)) },
        modifier = modifier,
    )
    if (choosing) {
        GymSheet(
            gym = gym,
            onChoose = {
                choosing = false
                onChoose(it)
            },
            onDismiss = { choosing = false },
        )
    }
}

/**
 * Where the user trains and, beside it, how far a recalculation of records has come. That takes no height of its own,
 * so that nothing below moves: without room beside the chip, it lies over the end of it.
 */
@Composable
internal fun GymAndProgress(
    state: WorkoutUiState,
    callbacks: WorkoutCallbacks,
) {
    Layout(
        contents =
            listOf<@Composable () -> Unit>(
                { GymChip(state.gym, callbacks.onSetGym) },
                { state.updatingRecords?.let { UpdatingRecordsPill(it) } },
            ),
        modifier = Modifier.padding(horizontal = 24.dp),
    ) { (chips, pills), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val chip = chips.single().measure(loose)
        val pill = pills.singleOrNull()?.measure(loose)
        layout(constraints.maxWidth, chip.height) {
            chip.placeRelative(0, 0)
            pill?.placeRelative(
                x = minOf(chip.width + 12.dp.roundToPx(), constraints.maxWidth - pill.width),
                y = (chip.height - pill.height) / 2,
            )
        }
    }
}

@Composable
private fun GymSheet(
    gym: WorkoutGymModel,
    onChoose: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    DenzBottomSheet(onDismiss = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).selectableGroup()) {
            Text(
                text = stringResource(R.string.workout_gym_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).semantics { heading() },
            )
            if (gym.choices.isEmpty()) {
                GymRow(stringResource(R.string.gym_everything_available), selected = true, onClick = onDismiss)
            }
            gym.choices.forEach { choice ->
                GymRow(choice.name, selected = choice.id == gym.selectedId, onClick = { onChoose(choice.id) })
            }
        }
    }
}

@Composable
private fun GymRow(
    name: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
                .heightIn(min = 56.dp)
                .padding(horizontal = 24.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(name, style = MaterialTheme.typography.bodyLarge)
    }
}
