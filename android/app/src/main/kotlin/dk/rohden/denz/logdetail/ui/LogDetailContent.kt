package dk.rohden.denz.logdetail.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.ExerciseStatusIcon
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.SetStatusIcon
import dk.rohden.denz.designsystem.SetValueField
import dk.rohden.denz.designsystem.missingValuesText
import dk.rohden.denz.designsystem.setValuesText
import dk.rohden.denz.designsystem.weightText
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.program.formatSetTime
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.workout.SetProgress
import dk.rohden.denz.domain.workout.Volume
import dk.rohden.denz.domain.workout.WorkoutState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** A note that can be edited by a tap where [onClick] is given, and is read as one either way. */
internal fun Modifier.noteAction(onClick: (() -> Unit)?): Modifier =
    if (onClick == null) {
        semantics(mergeDescendants = true) {}
    } else {
        clickable(onClick = onClick).heightIn(min = 48.dp)
    }

/** When, where and how much. */
@Composable
internal fun LogSummary(state: LogDetailUiState) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp)) {
        val lines =
            listOfNotNull(
                state.planNames
                    .joinToString(stringResource(R.string.workout_value_separator))
                    .takeIf { it.isNotEmpty() },
                state.startedAtMillis?.let { startText(it, state.zoneId) },
                state.durationSeconds?.let { stringResource(R.string.workout_duration, formatSetTime(it)) },
                when (state.outcome) {
                    WorkoutState.Known.COMPLETED -> stringResource(R.string.workout_status_completed)
                    WorkoutState.Known.AUTO_FINISHED -> stringResource(R.string.workout_auto_finished_state)
                    else -> null
                },
                stringResource(R.string.workout_in_progress).takeIf { state.inProgress },
                state.gymName?.let { stringResource(R.string.workout_training_at, it) },
                state.volume?.let { volumeText(it, state.units) },
            )
        lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
private fun startText(
    millis: Long,
    zoneId: String,
): String {
    val regional = LocalRegionalSettings.current
    val started = Instant.ofEpochMilli(millis).atZone(ZoneId.of(zoneId))
    val date = DateTimeFormatter.ofPattern(regional.datePattern, regional.locale).format(started)
    val time = DateTimeFormatter.ofPattern(regional.timePattern, regional.locale).format(started)
    return date + stringResource(R.string.workout_value_separator) + time
}

@Composable
private fun volumeText(
    volume: Volume,
    units: UnitDefaults,
): String {
    val parts =
        listOfNotNull(
            volume.kilograms.takeIf { it > 0 }?.let { weightText(it, units.weightUnit) },
            volume.bodyweightReps.takeIf { it > 0 }?.let {
                pluralStringResource(R.plurals.workout_bodyweight_reps, it, it)
            },
        ).ifEmpty { listOf(weightText(volume.kilograms, units.weightUnit)) }
    return stringResource(
        R.string.workout_volume,
        parts.joinToString(stringResource(R.string.workout_volume_separator)),
    )
}

@Composable
internal fun LogExercise(
    exercise: LogExerciseModel,
    units: UnitDefaults,
    openSet: String?,
    onToggleSet: (String) -> Unit,
    onExerciseNote: () -> Unit,
    onSetNote: (String) -> Unit,
    callbacks: LogCallbacks,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
) {
    val name = exercise.name?.full ?: stringResource(R.string.workout_exercise_missing)
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        Row(
            modifier = Modifier.padding(horizontal = 24.dp).semantics(mergeDescendants = true) { heading() },
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExerciseStatusIcon(exercise.status, Modifier.size(24.dp))
            Column(Modifier.weight(1f)) {
                exercise.name?.let { exerciseTitle(it) }
                    ?: Text(name, style = MaterialTheme.typography.titleMedium)
            }
        }
        exercise.planNote?.let { LogNote(R.string.workout_plan_note, it) }
        exercise.note?.let {
            LogNote(R.string.workout_exercise_note, it, onClick = onExerciseNote.takeIf { exercise.editable })
        }
        exercise.sets.forEach { set ->
            LogSet(
                set = set,
                assisted = exercise.assisted,
                units = units,
                open = set.editable && set.id == openSet,
                onToggle = { onToggleSet(set.id) },
                onNote = { onSetNote(set.id) },
                onRemove = { callbacks.onRemoveSet(set.id, name) },
                callbacks = callbacks,
            )
        }
        FlowRow(Modifier.padding(horizontal = 12.dp)) {
            if (exercise.canAddSet) {
                ExerciseAction(R.string.workout_add_set, name) { callbacks.onAddSet(exercise.id) }
            }
            if (exercise.editable && exercise.note == null) {
                ExerciseAction(R.string.workout_add_exercise_note, name, onExerciseNote)
            }
        }
    }
}

/** Every exercise offers the same actions, so each is read with the exercise's name. */
@Composable
private fun ExerciseAction(
    label: Int,
    exerciseName: String,
    onClick: () -> Unit,
) {
    val text = stringResource(label)
    val description = stringResource(R.string.workout_action_for_exercise, text, exerciseName)
    TextButton(onClick = onClick, modifier = Modifier.semantics { contentDescription = description }) { Text(text) }
}

@Composable
private fun LogSet(
    set: LogSetModel,
    assisted: Boolean,
    units: UnitDefaults,
    open: Boolean,
    onToggle: () -> Unit,
    onNote: () -> Unit,
    onRemove: () -> Unit,
    callbacks: LogCallbacks,
) {
    Column(Modifier.fillMaxWidth()) {
        val tap =
            if (set.editable) {
                Modifier.clickable(
                    onClickLabel = stringResource(if (open) R.string.workout_close_set else R.string.workout_edit_set),
                    onClick = onToggle,
                )
            } else {
                Modifier.semantics(mergeDescendants = true) {}
            }
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .then(
                        tap,
                    ).heightIn(min = 48.dp)
                    .padding(horizontal = 24.dp, vertical = 4.dp),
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
                val values = setValuesText(set.values, units, assisted)
                if (values.isNotEmpty()) Text(values, style = MaterialTheme.typography.bodyLarge)
                set.target?.let {
                    Text(
                        text = stringResource(R.string.workout_reference_target, setValuesText(it, units, assisted)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                set.note?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        }
        if (open) LogSetEditor(set, assisted, units, onNote, onRemove, callbacks)
    }
}

@Composable
private fun LogSetEditor(
    set: LogSetModel,
    assisted: Boolean,
    units: UnitDefaults,
    onNote: () -> Unit,
    onRemove: () -> Unit,
    callbacks: LogCallbacks,
) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        set.fields.forEach { field ->
            SetValueField(
                setId = set.id,
                field = field,
                values = set.shown,
                draft = set.drafts[field],
                assisted = assisted,
                units = units,
                onType = { text, locale -> callbacks.onType(set.id, field, text, locale) },
            )
        }
        val completed = set.status == SetProgress.COMPLETED
        missingValuesText(set.missing, assisted)?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        FlowRow {
            TextButton(
                onClick = { callbacks.onToggleCompleted(set.id) },
                enabled = completed || set.missing.isEmpty(),
            ) {
                Text(
                    stringResource(if (completed) R.string.workout_mark_skipped else R.string.workout_mark_completed),
                )
            }
            TextButton(onClick = onNote) {
                Text(stringResource(if (set.note == null) R.string.workout_add_note else R.string.workout_edit_note))
            }
            TextButton(onClick = onRemove) { Text(stringResource(R.string.workout_remove_set)) }
        }
    }
}
