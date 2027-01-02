package dk.rohden.denz.workout.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzBottomSheet
import dk.rohden.denz.records.ui.UpdatingRecordsPill

private val EDGE_LINE_HEIGHT = 3.dp

private enum class GymRowSlot { CHIP, PILL_WIDTH, PILL, LINE }

/** "Training at: <gym>", which opens the choice of gym. */
@Composable
internal fun GymChip(
    gym: WorkoutGymModel,
    onChoose: (String) -> Unit,
    modifier: Modifier = Modifier,
    roomUnderText: Dp = 0.dp,
) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    val name = gym.name ?: stringResource(R.string.gym_everything_available)
    AssistChip(
        onClick = { choosing = true },
        label = {
            // Moved, not padded: a wrapped chip must not grow, or it sticks out of its row and is painted over.
            Text(stringResource(R.string.workout_training_at, name), Modifier.offset(y = -roomUnderText))
        },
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
 * Where the user trains and how far a recalculation of records has come: a pill beside the chip while it fits there,
 * else a line on the chip's bottom edge. Neither takes height of its own, so that nothing below moves.
 */
@Composable
internal fun GymAndProgress(
    state: WorkoutUiState,
    callbacks: WorkoutCallbacks,
) {
    val percent = state.updatingRecords
    val room = if (percent == null) 0.dp else EDGE_LINE_HEIGHT
    // Subcomposed, so that only the form that shows is there for a screen reader.
    SubcomposeLayout(Modifier.padding(horizontal = 24.dp)) { constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val chip =
            subcompose(GymRowSlot.CHIP) {
                // The row keeps the chip's touch height, so that the line knows where the visible chip ends.
                CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                    GymChip(state.gym, callbacks.onSetGym, roomUnderText = room)
                }
            }.single().measure(loose)
        val height = maxOf(chip.height, 48.dp.roundToPx())
        val chipTop = (height - chip.height) / 2
        val gap = 12.dp.roundToPx()
        val fits =
            percent != null &&
                subcompose(GymRowSlot.PILL_WIDTH) {
                    UpdatingRecordsPill(percent, Modifier.clearAndSetSemantics {})
                }.single().maxIntrinsicWidth(height) <= constraints.maxWidth - chip.width - gap
        val pill =
            percent
                ?.takeIf { fits }
                ?.let { subcompose(GymRowSlot.PILL) { UpdatingRecordsPill(it) }.single().measure(loose) }
        // Between the chip's rounded corners.
        val inset = 8.dp.roundToPx()
        val line =
            percent
                ?.takeIf { !fits }
                ?.let {
                    subcompose(GymRowSlot.LINE) { UpdatingRecordsLine(it) }
                        .single()
                        .measure(Constraints.fixed(chip.width - 2 * inset, EDGE_LINE_HEIGHT.roundToPx()))
                }
        layout(constraints.maxWidth, height) {
            chip.placeRelative(0, chipTop)
            pill?.placeRelative(chip.width + gap, (height - pill.height) / 2)
            line?.placeRelative(inset, chipTop + chip.height - line.height)
        }
    }
}

@Composable
private fun UpdatingRecordsLine(percent: Int) {
    val description = stringResource(R.string.record_updating, percent)
    LinearProgressIndicator(
        progress = { percent / 100f },
        modifier = Modifier.clearAndSetSemantics { contentDescription = description },
        gapSize = 0.dp,
        drawStopIndicator = {},
    )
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
