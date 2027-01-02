package dk.rohden.denz.workout.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.core.layout.WindowSizeClass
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
import dk.rohden.denz.designsystem.missingValuesText
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.timer.RestTimer
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetProgress
import dk.rohden.denz.notifications.ui.AskOnFirstWorkoutStart
import java.util.Locale

const val WORKOUT_CONTENT_TAG = "workout_content"

private val ListPaneWidth = 320.dp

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
    val onApplySuggestion: (String) -> Unit = {},
    val onDoNow: (String) -> Unit = {},
    val onAddExercise: () -> Unit = {},
    val onJump: (String) -> Unit = {},
    val onReorder: (List<String>) -> Unit = {},
    val onAddSet: (String) -> Unit = {},
    val onSkipSet: (String) -> Unit = {},
    val onReopenSet: (String) -> Unit = {},
    val onRemoveSet: (String) -> Unit = {},
    val onUndoChange: (Long) -> Unit = {},
    val onUndoChangeDismiss: (Long) -> Unit = {},
    /** Set by the screen, which holds the editor. */
    val onOpenNote: (EditedNote) -> Unit = {},
    val onNote: (EditedNote, String) -> Unit = { _, _ -> },
    val onSkipRest: () -> Unit = {},
    val onExtendRest: () -> Unit = {},
    val restMillisLeft: (RestTimer) -> Long = { 0 },
    val onCelebrationShown: (Long) -> Unit = {},
    /** Set by the screen, which decides where a new record is celebrated. */
    val celebratedBadge: CelebratedBadge = CelebratedBadge(),
)

@Composable
fun WorkoutRoute(
    viewModel: WorkoutViewModel,
    onNavigateUp: () -> Unit,
    onShowSummary: () -> Unit,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
    exercisePicker: ExercisePickerSlot,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var adding by rememberSaveable { mutableStateOf(false) }
    var replacing by rememberSaveable { mutableStateOf<String?>(null) }
    val closePicker = {
        adding = false
        replacing = null
    }
    LeaveWhenGone(state, onNavigateUp, onShowSummary)
    AskOnFirstWorkoutStart(viewModel.notificationPermission)
    FollowVisibility(onShow = viewModel::opened, onHide = viewModel::hidden)

    WorkoutScreen(
        state = state,
        callbacks =
            WorkoutCallbacks(
                onNavigateUp = onNavigateUp,
                onSetDone = setDoneOnThisDevice(state, viewModel::setDone),
                onUndoSet = viewModel::undoSet,
                onType = { set, field, text, locale -> viewModel.values.type(set, field, text, locale) },
                onCloseSet = viewModel.values::clearDrafts,
                onSkipExercise = viewModel.changes::skipExercise,
                onRename = viewModel::rename,
                onFinish = viewModel::finish,
                onDiscard = viewModel::discard,
                onStep = viewModel.values::step,
                onSetGym = viewModel::setGym,
                onUseWeight = viewModel.values::useWeight,
                onSwitchOption = viewModel.changes::switchOption,
                onApplySuggestion = viewModel.values::useSuggestion,
                onReplaceExercise = { replacing = it },
                onDoNow = viewModel.changes::doNow,
                onAddExercise = { adding = true },
                onJump = viewModel.order::jump,
                onReorder = viewModel.order::reorder,
                onAddSet = viewModel.changes::addSet,
                onSkipSet = viewModel.changes::skipSet,
                onReopenSet = viewModel.changes::reopenSet,
                onRemoveSet = viewModel.changes::removeSet,
                onUndoChange = viewModel.changes::undo,
                onUndoChangeDismiss = viewModel.changes.offered::dismiss,
                onNote = viewModel.notes::write,
                onSkipRest = viewModel.rest::skip,
                onExtendRest = viewModel.rest::extendBy30,
                restMillisLeft = viewModel.rest::millisLeft,
                onCelebrationShown = viewModel.celebration::shown,
            ),
        exerciseTitle = exerciseTitle,
        modifier = modifier,
    )
    if (adding || replacing != null) {
        exercisePicker(
            { exerciseId, optionId ->
                replacing?.let { viewModel.changes.replace(it, exerciseId, optionId) }
                    ?: viewModel.changes.addExercise(exerciseId, optionId)
                closePicker()
            },
            closePicker,
        )
    }
}

/** Leaves the screen once the workout is not the active one any more, to its log after a finish. */
@Composable
private fun LeaveWhenGone(
    state: WorkoutUiState,
    onNavigateUp: () -> Unit,
    onShowSummary: () -> Unit,
) {
    val leave by rememberUpdatedState(onNavigateUp)
    val showSummary by rememberUpdatedState(onShowSummary)
    LaunchedEffect(state.gone) {
        if (state.gone) {
            if (state.finished) showSummary() else leave()
        }
    }
}

/** Lets the user pick an exercise with its equipment, given as their ids. */
typealias ExercisePickerSlot = @Composable (onPick: (String, String) -> Unit, onDismiss: () -> Unit) -> Unit

/** The focus screen: the current exercise, the progress of the session and one pinned action. */
@Composable
fun WorkoutScreen(
    state: WorkoutUiState,
    callbacks: WorkoutCallbacks,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
    modifier: Modifier = Modifier,
) {
    var renaming by rememberSaveable { mutableStateOf(false) }
    var noting by rememberSaveable { mutableStateOf<EditedNote?>(null) }
    val note = OverflowAction(stringResource(R.string.workout_note)) { noting = EditedNote(NoteKind.WORKOUT) }
    val rename = OverflowAction(stringResource(R.string.workout_rename)) { renaming = true }
    val discard = OverflowAction(stringResource(R.string.workout_discard), callbacks.onDiscard)
    val celebratedBadge = remember { CelebratedBadge() }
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
        overflowActions = listOfNotNull(rename.takeIf { state.canRename }, note, discard),
        pinnedActions = { if (state.loaded) ActionBar(state, callbacks) },
        undoPrompt = state.undo,
        onUndo = callbacks.onUndoChange,
        onUndoPromptDismiss = callbacks.onUndoChangeDismiss,
    ) { padding ->
        val shownCallbacks = callbacks.copy(onOpenNote = { noting = it }, celebratedBadge = celebratedBadge)
        WorkoutContent(state, padding, shownCallbacks, exerciseTitle)
        noting?.let { NoteSheet(it, state, callbacks.onNote) { noting = null } }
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
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var changing by rememberSaveable { mutableStateOf<String?>(null) }
    val current = state.exercises.firstOrNull { it.id == state.currentExerciseId }
    val toggleSet = { setId: String ->
        editing?.let(callbacks.onCloseSet)
        editing = setId.takeIf { it != editing }
    }
    val twoPanes =
        currentWindowAdaptiveInfoV2()
            .windowSizeClass
            .isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND)
    val currentPane: @Composable (Modifier, PaddingValues) -> Unit = { modifier, contentPadding ->
        CurrentExercisePane(
            state = state,
            callbacks = callbacks,
            exerciseTitle = exerciseTitle,
            editing = editing,
            onToggleSet = toggleSet,
            onChange = { changing = it },
            contentPadding = contentPadding,
            modifier = modifier,
        )
    }
    // Nothing that keeps its place may be composed empty first: the sheet would forget that it was expanded.
    if (!state.loaded) return
    // The announcer and the brief badge lie over the content, so that they take no room.
    Box(Modifier.fillMaxSize().padding(padding)) {
        Column(Modifier.fillMaxSize()) {
            GymAndProgress(state, callbacks)
            if (twoPanes) {
                Row(Modifier.fillMaxWidth().weight(1f)) {
                    ExerciseList(
                        state = state,
                        callbacks = callbacks,
                        exerciseTitle = exerciseTitle,
                        editing = editing,
                        onToggleSet = toggleSet,
                        onLeave = {},
                        modifier = Modifier.width(ListPaneWidth).fillMaxHeight(),
                    )
                    VerticalDivider()
                    currentPane(Modifier.weight(1f).fillMaxHeight(), PaddingValues())
                }
            } else {
                ExerciseSheet(
                    state = state,
                    callbacks = callbacks,
                    exerciseTitle = exerciseTitle,
                    editing = editing,
                    onToggleSet = toggleSet,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                ) { sheetPadding -> currentPane(Modifier.fillMaxSize(), sheetPadding) }
            }
        }
        RecordOverlays(state, callbacks.celebratedBadge, callbacks.onCelebrationShown)
    }
    val change = current?.change
    if (change != null && current.id == changing) {
        ChangeSheet(current, change, state.gym.name, callbacks, onDismiss = { changing = null })
    }
}

@Composable
private fun CurrentExercisePane(
    state: WorkoutUiState,
    callbacks: WorkoutCallbacks,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
    editing: String?,
    onToggleSet: (String) -> Unit,
    onChange: (String) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val current = state.exercises.firstOrNull { it.id == state.currentExerciseId }
    val listState = rememberLazyListState()
    val currentFields =
        Modifier.keepCurrentSetInView(
            listState,
            current,
            contentPadding.calculateBottomPadding(),
            state.rest?.timer?.id,
        )
    LazyColumn(
        state = listState,
        modifier = modifier.testTag(WORKOUT_CONTENT_TAG),
        contentPadding = contentPadding,
    ) {
        item(key = "rest") { RestPanelSlot(state.rest, state.units, callbacks) }
        if (state.exercises.isEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.workout_no_exercises),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                )
            }
        }
        current?.let {
            currentExercise(
                it,
                state,
                callbacks,
                exerciseTitle,
                editing,
                onToggleSet,
                currentFields,
            ) { onChange(it.id) }
            upNext(state.exercises, it)
        }
        if (state.canAddExercise) {
            item(key = "add-exercise") {
                TextButton(onClick = callbacks.onAddExercise, modifier = Modifier.padding(horizontal = 12.dp)) {
                    Text(stringResource(R.string.workout_add_exercise))
                }
            }
        }
    }
}

/** Names the exercise that follows the current one. */
private fun LazyListScope.upNext(
    exercises: List<WorkoutExerciseModel>,
    current: WorkoutExerciseModel,
) {
    val index = exercises.indexOf(current)
    val next = (exercises.drop(index + 1) + exercises.take(index)).firstOrNull { it.hasPending } ?: return
    item(key = "up-next") {
        val name = next.name?.full ?: stringResource(R.string.workout_exercise_missing)
        Text(
            text = stringResource(R.string.workout_up_next, name),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
        )
    }
}

internal fun LazyListScope.sets(
    exercise: WorkoutExerciseModel,
    state: WorkoutUiState,
    callbacks: WorkoutCallbacks,
    editing: String?,
    onToggleSet: (String) -> Unit,
    currentFields: Modifier = Modifier,
) {
    // Captured by themselves, so that a row is redrawn only when what it shows changes.
    val onOpenNote = callbacks.onOpenNote
    val openNote = { kind: NoteKind, id: String -> onOpenNote(EditedNote(kind, id)) }
    items(exercise.sets, key = { it.id }) { set ->
        val celebrating = callbacks.celebratedBadge.isOnSet(state.pbCelebration, set.id)
        SetRow(
            set = set,
            assisted = exercise.assisted,
            units = state.units,
            editing = editing == set.id,
            onToggle = { onToggleSet(set.id) },
            input = ValueInput(callbacks.onType, callbacks.onStep),
            actions =
                SetActions(
                    onSkip = callbacks.onSkipSet,
                    onReopen = callbacks.onReopenSet,
                    onNote = { onOpenNote(EditedNote(NoteKind.SET, it)) },
                    onRemove = callbacks.onRemoveSet,
                ),
            fieldsModifier = if (set.status == SetProgress.CURRENT) currentFields else Modifier,
            celebrating = celebrating,
            // Only where it is needed, so that no other row is redrawn for it.
            badgeModifier = if (celebrating) Modifier.sighted(callbacks.celebratedBadge, set.id) else Modifier,
        )
    }
    val addNote = exercise.canNote && exercise.note == null
    val addMachineNote = exercise.machineNote?.isEmpty() == true
    if (exercise.canAddSet || addNote || addMachineNote) {
        item(key = "add-${exercise.id}") {
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                if (exercise.canAddSet) {
                    TextButton(onClick = { callbacks.onAddSet(exercise.id) }) {
                        Text(stringResource(R.string.workout_add_set))
                    }
                }
                if (addNote) {
                    TextButton(onClick = { openNote(NoteKind.EXERCISE, exercise.id) }) {
                        Text(stringResource(R.string.workout_add_note))
                    }
                }
                if (addMachineNote) {
                    TextButton(onClick = { openNote(NoteKind.MACHINE, exercise.id) }) {
                        Text(stringResource(R.string.workout_add_machine_note))
                    }
                }
            }
        }
    }
}

private fun LazyListScope.currentExercise(
    exercise: WorkoutExerciseModel,
    state: WorkoutUiState,
    callbacks: WorkoutCallbacks,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
    editing: String?,
    onToggleSet: (String) -> Unit,
    currentFields: Modifier,
    onChange: () -> Unit,
) {
    // Each row above the sets has its place also while it is empty: what it shows is read after the screen is first
    // laid out, and a row added above would move a restored scroll position.
    item(key = "current") { CurrentHeader(exercise, exerciseTitle, onChange) }
    item(key = "pills") {
        if (exercise.hasPills) ExercisePills(exercise, state, callbacks, Modifier.padding(horizontal = 24.dp))
    }
    if (exercise.hasNotes) notes(exercise, callbacks.onOpenNote) else item(key = "notes-${exercise.id}") {}
    item(key = "plates") {
        exercise.plates?.let {
            PlateCalculator(it, state.weightUnit, callbacks.onUseWeight, Modifier.padding(horizontal = 12.dp))
        }
    }
    item(key = "read-only") {
        if (exercise.readOnly) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
                Text(stringResource(R.string.workout_cannot_read), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { callbacks.onSkipExercise(exercise.id) }) {
                    Text(stringResource(R.string.workout_skip_exercise))
                }
            }
        }
    }
    sets(exercise, state, callbacks, editing, onToggleSet, currentFields)
}

@Composable
private fun CurrentHeader(
    exercise: WorkoutExerciseModel,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
    onChange: () -> Unit,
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
        if (exercise.change != null) {
            TextButton(onClick = onChange) { Text(stringResource(R.string.workout_change)) }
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
private fun setDoneHint(action: PrimaryAction.SetDone): String? =
    if (action.readOnly) {
        stringResource(R.string.workout_cannot_read)
    } else {
        missingValuesText(action.missing, action.assisted)
    }
