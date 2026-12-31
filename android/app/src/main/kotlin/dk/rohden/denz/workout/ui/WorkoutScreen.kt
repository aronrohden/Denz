package dk.rohden.denz.workout.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.DetailPopup
import dk.rohden.denz.designsystem.ExerciseStatusIcon
import dk.rohden.denz.designsystem.OverflowAction
import dk.rohden.denz.designsystem.PillDetail
import dk.rohden.denz.designsystem.PinnedActionBar
import dk.rohden.denz.designsystem.TopBarAction
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.workout.SetField
import java.util.Locale

const val WORKOUT_CONTENT_TAG = "workout_content"

@Immutable
data class WorkoutCallbacks(
    val onNavigateUp: () -> Unit = {},
    val onSetDone: (String) -> Unit = {},
    val onUndoSet: () -> Unit = {},
    val onType: (String, SetField, String, Locale) -> Unit = { _, _, _, _ -> },
    val onCloseSet: (String) -> Unit = {},
    val onSkipExercise: (String) -> Unit = {},
    val onRename: (String) -> Unit = {},
    val onFinish: () -> Unit = {},
    val onDiscard: () -> Unit = {},
    val onStep: (String, SetField, Boolean) -> Unit = { _, _, _ -> },
    val onSetGym: (String) -> Unit = {},
    val onUseWeight: (String, Double) -> Unit = { _, _ -> },
    val onSwitchOption: (String, String) -> Unit = { _, _ -> },
    val onReplaceExercise: (String) -> Unit = {},
)

@Composable
fun WorkoutRoute(
    viewModel: WorkoutViewModel,
    onNavigateUp: () -> Unit,
    onShowLog: () -> Unit,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val leave by rememberUpdatedState(onNavigateUp)
    val showLog by rememberUpdatedState(onShowLog)
    LaunchedEffect(state.gone) {
        if (state.gone) {
            if (state.finished) showLog() else leave()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.values.flush() }
    DisposableEffect(viewModel) { onDispose { viewModel.values.flush() } }
    WorkoutScreen(
        state = state,
        callbacks =
            WorkoutCallbacks(
                onNavigateUp = onNavigateUp,
                onSetDone = viewModel::setDone,
                onUndoSet = viewModel::undoSet,
                onType = { set, field, text, locale -> viewModel.values.type(set, field, text, locale) },
                onCloseSet = viewModel.values::clearDrafts,
                onSkipExercise = viewModel::skipExercise,
                onRename = viewModel::rename,
                onFinish = viewModel::finish,
                onDiscard = viewModel::discard,
                onStep = viewModel.values::step,
                onSetGym = viewModel::setGym,
                onUseWeight = viewModel.values::useWeight,
                onSwitchOption = viewModel::switchOption,
            ),
        exerciseTitle = exerciseTitle,
        modifier = modifier,
    )
}

/** The focus screen: the current exercise, the other exercises with their status, and one pinned action. */
@Composable
fun WorkoutScreen(
    state: WorkoutUiState,
    callbacks: WorkoutCallbacks,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
    modifier: Modifier = Modifier,
) {
    var renaming by rememberSaveable { mutableStateOf(false) }
    val rename = OverflowAction(stringResource(R.string.workout_rename)) { renaming = true }
    val discard = OverflowAction(stringResource(R.string.workout_discard), callbacks.onDiscard)
    DenzScaffold(
        title = state.name,
        modifier = modifier,
        navigationIcon = {
            DenzIconButton(
                icon = DenzIcons.Unfold.drawable,
                label = stringResource(R.string.workout_minimise),
                onClick = callbacks.onNavigateUp,
            )
        },
        actions =
            listOf(TopBarAction(DenzIcons.Finish, stringResource(R.string.workout_finish), callbacks.onFinish)),
        overflowActions = listOfNotNull(rename.takeIf { state.canRename }, discard),
        pinnedActions = { if (state.loaded) ActionBar(state, callbacks) },
    ) { padding ->
        WorkoutContent(state, padding, callbacks, exerciseTitle)
        if (renaming) {
            RenameSheet(name = state.name, onRename = callbacks.onRename, onDismiss = { renaming = false })
        }
    }
}

@Composable
private fun WorkoutContent(
    state: WorkoutUiState,
    padding: PaddingValues,
    callbacks: WorkoutCallbacks,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val toggleSet = { setId: String ->
        editing?.let(callbacks.onCloseSet)
        editing = setId.takeIf { it != editing }
    }
    Column(Modifier.fillMaxSize().padding(padding)) {
        if (state.loaded) GymChip(state.gym, callbacks.onSetGym, Modifier.padding(horizontal = 24.dp))
        LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f).testTag(WORKOUT_CONTENT_TAG)) {
            if (state.loaded && state.exercises.isEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.workout_no_exercises),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                    )
                }
            }
            state.exercises.firstOrNull { it.id == state.currentExerciseId }?.let { current ->
                currentExercise(current, state, callbacks, exerciseTitle, editing, toggleSet)
            }
            exerciseOverview(state, callbacks, expanded, { expanded = it }, editing, toggleSet)
        }
    }
}

/** Every exercise with its status; one that is not current shows its sets on a tap. */
private fun LazyListScope.exerciseOverview(
    state: WorkoutUiState,
    callbacks: WorkoutCallbacks,
    expanded: String?,
    onExpand: (String?) -> Unit,
    editing: String?,
    onToggleSet: (String) -> Unit,
) {
    if (state.exercises.isNotEmpty()) {
        item(key = "exercises") {
            Text(
                text = stringResource(R.string.workout_exercises),
                style = MaterialTheme.typography.titleMedium,
                modifier =
                    Modifier
                        .padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 8.dp)
                        .semantics { heading() },
            )
        }
    }
    state.exercises.forEach { exercise ->
        val isCurrent = exercise.id == state.currentExerciseId
        item(key = "row-${exercise.id}") {
            ExerciseRow(
                exercise = exercise,
                onClick = { onExpand(exercise.id.takeIf { it != expanded }) }.takeUnless { isCurrent },
            )
        }
        if (!isCurrent && exercise.id == expanded) {
            items(exercise.sets, key = { it.id }) { set ->
                SetRow(
                    set = set,
                    assisted = exercise.assisted,
                    units = state.units,
                    editing = editing == set.id,
                    onToggle = { onToggleSet(set.id) },
                    input = callbacks.valueInput,
                )
            }
        }
    }
}

private val WorkoutCallbacks.valueInput: ValueInput get() = ValueInput(onType, onStep)

private fun LazyListScope.currentExercise(
    exercise: WorkoutExerciseModel,
    state: WorkoutUiState,
    callbacks: WorkoutCallbacks,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
    editing: String?,
    onToggleSet: (String) -> Unit,
) {
    item(key = "current") { CurrentHeader(exercise, exerciseTitle) }
    exercise.missingEquipment?.let { missing ->
        item(key = "missing-equipment") {
            MissingEquipmentPill(
                missing = missing,
                gym = state.gym.name.orEmpty(),
                onSwitch = { callbacks.onSwitchOption(exercise.id, it) },
                onReplace = { callbacks.onReplaceExercise(exercise.id) },
                modifier = Modifier.padding(horizontal = 24.dp),
            )
        }
    }
    exercise.plates?.let { plates ->
        item(key = "plates") {
            PlateCalculator(plates, state.weightUnit, callbacks.onUseWeight, Modifier.padding(horizontal = 12.dp))
        }
    }
    if (exercise.readOnly) {
        item(key = "read-only") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
                Text(stringResource(R.string.workout_cannot_read), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { callbacks.onSkipExercise(exercise.id) }) {
                    Text(stringResource(R.string.workout_skip_exercise))
                }
            }
        }
    }
    items(exercise.sets, key = { it.id }) { set ->
        SetRow(
            set = set,
            assisted = exercise.assisted,
            units = state.units,
            editing = editing == set.id,
            onToggle = { onToggleSet(set.id) },
            input = callbacks.valueInput,
        )
    }
}

@Composable
private fun CurrentHeader(
    exercise: WorkoutExerciseModel,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
) {
    var help by rememberSaveable { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExerciseStatusIcon(exercise.status, Modifier.size(24.dp))
        Column(Modifier.weight(1f).semantics { heading() }) {
            exercise.name?.let { exerciseTitle(it) }
                ?: Text(stringResource(R.string.workout_exercise_missing), style = MaterialTheme.typography.titleMedium)
        }
        val label = stringResource(R.string.workout_help)
        DetailPopup(
            detail = PillDetail(label, stringResource(R.string.workout_help_text)),
            visible = help,
            onDismiss = { help = false },
        ) {
            DenzIconButton(icon = DenzIcons.Help.drawable, label = label, onClick = { help = true })
        }
    }
}

/** An exercise with its status and working sets done; a tap shows its sets. */
@Composable
private fun ExerciseRow(
    exercise: WorkoutExerciseModel,
    onClick: (() -> Unit)?,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .then(onClick?.let { Modifier.clickable(onClick = it) } ?: Modifier)
                .semantics(mergeDescendants = true) {}
                .heightIn(min = 48.dp)
                .padding(horizontal = 24.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExerciseStatusIcon(exercise.status, Modifier.size(24.dp))
        Text(
            text = exercise.name?.full ?: stringResource(R.string.workout_exercise_missing),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Text(
            text =
                stringResource(R.string.workout_exercise_progress, exercise.completedSets, exercise.workingSets),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

@Composable
private fun ActionBar(
    state: WorkoutUiState,
    callbacks: WorkoutCallbacks,
) {
    val primary = state.primary
    PinnedActionBar {
        if (state.canUndoSet) {
            TextButton(
                onClick = callbacks.onUndoSet,
                modifier = Modifier.align(Alignment.Bottom).heightIn(min = 56.dp),
            ) { Text(stringResource(R.string.action_undo)) }
        }
        Column(Modifier.weight(1f)) {
            (primary as? PrimaryAction.SetDone)?.let { setDoneHint(it) }?.let { hint ->
                Text(
                    text = hint,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
            Button(
                onClick = {
                    when (primary) {
                        is PrimaryAction.SetDone -> callbacks.onSetDone(primary.setId)
                        PrimaryAction.Finish -> callbacks.onFinish()
                    }
                },
                enabled = primary !is PrimaryAction.SetDone || (primary.missing.isEmpty() && !primary.readOnly),
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) {
                Text(
                    stringResource(
                        if (primary is PrimaryAction.SetDone) {
                            R.string.workout_set_done
                        } else {
                            R.string.workout_finish_workout
                        },
                    ),
                )
            }
        }
    }
}

/** Why SET DONE waits, or null while it does not. */
@Composable
private fun setDoneHint(action: PrimaryAction.SetDone): String? {
    if (action.readOnly) return stringResource(R.string.workout_cannot_read)
    val missing =
        action.missing.map { field ->
            stringResource(
                when (field) {
                    SetField.REPS -> {
                        R.string.workout_missing_reps
                    }

                    SetField.WEIGHT -> {
                        if (action.assisted) R.string.workout_missing_assistance else R.string.workout_missing_weight
                    }

                    SetField.DISTANCE -> {
                        R.string.workout_missing_distance
                    }

                    SetField.DURATION -> {
                        R.string.workout_missing_duration
                    }
                },
            )
        }
    return when (missing.size) {
        0 -> null
        1 -> stringResource(R.string.workout_enter, missing[0])
        else -> stringResource(R.string.workout_enter_both, missing[0], missing[1])
    }
}
