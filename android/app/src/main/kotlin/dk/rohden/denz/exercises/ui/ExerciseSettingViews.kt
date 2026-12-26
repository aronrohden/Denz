package dk.rohden.denz.exercises.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzBottomSheet
import dk.rohden.denz.designsystem.DurationEntry
import dk.rohden.denz.designsystem.DurationStepper
import dk.rohden.denz.designsystem.ExplainedChoice
import dk.rohden.denz.designsystem.ExplainedOption
import dk.rohden.denz.designsystem.NameTooltip
import dk.rohden.denz.designsystem.denzIcon
import dk.rohden.denz.domain.exercise.COOLDOWN_SECONDS
import dk.rohden.denz.domain.exercise.COOLDOWN_STEP_SECONDS
import dk.rohden.denz.domain.exercise.ExerciseIcon
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.cooldownText
import dk.rohden.denz.domain.exercise.parseCooldown

private const val SECONDS_PER_MINUTE = 60

@get:StringRes
private val TrackingType.Known.labelResourceId: Int
    get() =
        when (this) {
            TrackingType.Known.REPS_WEIGHT -> R.string.exercise_tracking_reps_weight
            TrackingType.Known.REPS -> R.string.exercise_tracking_reps
            TrackingType.Known.DURATION -> R.string.exercise_tracking_duration
            TrackingType.Known.DISTANCE -> R.string.exercise_tracking_distance
            TrackingType.Known.DISTANCE_DURATION -> R.string.exercise_tracking_distance_duration
            TrackingType.Known.WEIGHT_DISTANCE -> R.string.exercise_tracking_weight_distance
        }

@get:StringRes
private val TrackingType.Known.explanationResourceId: Int
    get() =
        when (this) {
            TrackingType.Known.REPS_WEIGHT -> R.string.exercise_tracking_reps_weight_explanation
            TrackingType.Known.REPS -> R.string.exercise_tracking_reps_explanation
            TrackingType.Known.DURATION -> R.string.exercise_tracking_duration_explanation
            TrackingType.Known.DISTANCE -> R.string.exercise_tracking_distance_explanation
            TrackingType.Known.DISTANCE_DURATION -> R.string.exercise_tracking_distance_duration_explanation
            TrackingType.Known.WEIGHT_DISTANCE -> R.string.exercise_tracking_weight_distance_explanation
        }

@Composable
internal fun TrackingTypeChoice(
    uiState: ExerciseEditorUiState,
    onSelect: (TrackingType.Known) -> Unit,
) {
    val locked = uiState.trackingLocked
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TrackingTypeValue(uiState.trackingType, !uiState.unsupported && !locked, onSelect, Modifier.weight(1f))
        if (locked) LockPill(R.string.exercise_tracking_locked_reason)
    }
}

@Composable
private fun TrackingTypeValue(
    selected: TrackingType,
    enabled: Boolean,
    onSelect: (TrackingType.Known) -> Unit,
    modifier: Modifier = Modifier,
) {
    ExplainedChoice(
        title = stringResource(R.string.exercise_tracking),
        selectedIndex = TrackingType.Known.entries.indexOf(selected),
        selectedLabel =
            stringResource(
                (selected as? TrackingType.Known)?.labelResourceId ?: R.string.exercise_tracking_unknown,
            ),
        options =
            TrackingType.Known.entries.map {
                ExplainedOption(stringResource(it.labelResourceId), stringResource(it.explanationResourceId))
            },
        onSelect = { onSelect(TrackingType.Known.entries[it]) },
        modifier = modifier,
        enabled = enabled,
    )
}

/** The exercise's icon; a tap opens the grid of icons to pick from. */
@Composable
internal fun IconChoice(
    selected: ExerciseIcon,
    onSelect: (ExerciseIcon) -> Unit,
) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { choosing = true }
                .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(painterResource(selected.denzIcon.drawable), contentDescription = null)
        Column {
            Text(
                text = stringResource(R.string.exercise_icon),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(selected.labelResourceId),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (choosing) {
        DenzBottomSheet(onDismiss = { choosing = false }) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
                Text(
                    text = stringResource(R.string.exercise_icon_picker_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { heading() },
                )
                FlowRow(Modifier.padding(vertical = 16.dp)) {
                    ExerciseIcon.entries.forEach { icon ->
                        IconCell(icon, icon == selected) {
                            choosing = false
                            onSelect(icon)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IconCell(
    icon: ExerciseIcon,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val name = stringResource(icon.labelResourceId)
    val colours = MaterialTheme.colorScheme
    NameTooltip(name) {
        Surface(
            color = if (selected) colours.secondaryContainer else colours.surfaceContainerLow,
            contentColor = if (selected) colours.onSecondaryContainer else colours.onSurfaceVariant,
            shape = MaterialTheme.shapes.medium,
        ) {
            Box(
                modifier =
                    Modifier
                        .size(64.dp)
                        .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
                        .semantics { contentDescription = name },
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(icon.denzIcon.drawable), contentDescription = null)
            }
        }
    }
}

@Composable
internal fun CooldownStepper(
    seconds: Int,
    onChange: (Int) -> Unit,
) {
    val minutes = seconds / SECONDS_PER_MINUTE
    val rest = seconds % SECONDS_PER_MINUTE
    DurationStepper(
        label = stringResource(R.string.exercise_cooldown),
        value = seconds,
        min = COOLDOWN_SECONDS.first,
        max = COOLDOWN_SECONDS.last,
        valueText = cooldownText(seconds),
        spokenValue =
            stringResource(
                R.string.exercise_cooldown_spoken,
                pluralStringResource(R.plurals.exercise_cooldown_minutes, minutes, minutes),
                pluralStringResource(R.plurals.exercise_cooldown_seconds, rest, rest),
            ),
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        step = COOLDOWN_STEP_SECONDS,
        entry =
            DurationEntry(
                label = stringResource(R.string.stepper_enter_minutes_seconds),
                format = ::cooldownText,
                parse = ::parseCooldown,
                keyboardType = KeyboardType.Text,
            ),
    )
}
