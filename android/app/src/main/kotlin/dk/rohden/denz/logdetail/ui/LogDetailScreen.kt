package dk.rohden.denz.logdetail.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.AutoFinishNote
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.OverflowAction
import dk.rohden.denz.designsystem.PinnedActionBar
import dk.rohden.denz.designsystem.TextEditorSheet
import dk.rohden.denz.designsystem.TopBarAction
import dk.rohden.denz.designsystem.noteErrorText
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.program.NOTES_MAX_CODE_POINTS
import dk.rohden.denz.domain.workout.NoteTarget
import dk.rohden.denz.domain.workout.SetField
import java.util.Locale

@Composable
fun LogDetailRoute(
    viewModel: LogDetailViewModel,
    onNavigateUp: () -> Unit,
    onActive: (String) -> Unit,
    onOpenProgram: (String) -> Unit,
    onOpenSummary: () -> Unit,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val leave by rememberUpdatedState(onNavigateUp)
    val openWorkout by rememberUpdatedState(onActive)
    LaunchedEffect(state.gone, state.activeId) {
        state.activeId?.let(openWorkout) ?: if (state.gone) leave() else Unit
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.actions.flush() }
    val actions = viewModel.actions
    LogDetailScreen(
        state = state,
        onNavigateUp = onNavigateUp,
        exerciseTitle = exerciseTitle,
        modifier = modifier,
        callbacks =
            LogCallbacks(
                onType = actions::type,
                onToggleCompleted = actions::toggleCompleted,
                onAddSet = actions::addSet,
                onRemoveSet = actions::removeSet,
                onNote = actions::writeNote,
                onDiscard = actions::discard,
                onSaveAsSession = actions.session::save,
                onOpenProgram = onOpenProgram,
                onOpenSummary = onOpenSummary,
                onContinueHere = viewModel::continueHere,
                onDismissReview = viewModel::dismissReview,
                onUndo = actions.offers::undo,
                onUndoPromptDismiss = actions.offers::handled,
                onMessageDismiss = { actions.messageHandled() },
            ),
    )
}

/** The note being edited, as it is kept over a configuration change: its kind and the id it belongs to. */
private const val WORKOUT_NOTE = "workout"
private const val EXERCISE_NOTE = "exercise/"
private const val SET_NOTE = "set/"

@Composable
fun LogDetailScreen(
    state: LogDetailUiState,
    onNavigateUp: () -> Unit,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
    modifier: Modifier = Modifier,
    callbacks: LogCallbacks = LogCallbacks(),
) {
    var openSet by rememberSaveable { mutableStateOf<String?>(null) }
    var note by rememberSaveable { mutableStateOf<String?>(null) }
    val overflow = logOverflow(state, callbacks) { note = WORKOUT_NOTE }
    DenzScaffold(
        title = state.name,
        modifier = modifier,
        navigationIcon = {
            DenzIconButton(
                icon = DenzIcons.NavigateUp.drawable,
                label = stringResource(R.string.action_navigate_up),
                onClick = onNavigateUp,
            )
        },
        actions = logActions(state, callbacks),
        overflowActions = overflow,
        pinnedActions = { LogActionBar(state, callbacks) },
        undoPrompt = state.undo,
        onUndo = callbacks.onUndo,
        onUndoPromptDismiss = callbacks.onUndoPromptDismiss,
        messagePrompt = state.message,
        onMessageDismiss = callbacks.onMessageDismiss,
    ) { padding ->
        LazyColumn(modifier = Modifier.fillMaxWidth(), contentPadding = padding) {
            item(key = "summary") { LogSummary(state) }
            state.skippedByAutoFinish?.let { skipped ->
                item(key = "review") {
                    AutoFinishNote(
                        skipped,
                        callbacks.onDismissReview,
                        Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                    )
                }
            }
            state.note?.let { text ->
                item(key = "note") {
                    LogNote(R.string.workout_note, text, onClick = { note = WORKOUT_NOTE }.takeIf { state.editable })
                }
            }
            items(state.exercises, key = { it.id }) { exercise ->
                LogExercise(
                    exercise = exercise,
                    units = state.units,
                    openSet = openSet,
                    onToggleSet = { openSet = it.takeIf { id -> id != openSet } },
                    onExerciseNote = { note = EXERCISE_NOTE + exercise.id },
                    onSetNote = { note = SET_NOTE + it },
                    callbacks = callbacks,
                    exerciseTitle = exerciseTitle,
                )
            }
        }
    }
    note?.let { LogNoteSheet(it, state, callbacks.onNote) { note = null } }
}

/** A workout has a summary once it has ended. */
@Composable
private fun logActions(
    state: LogDetailUiState,
    callbacks: LogCallbacks,
) = listOfNotNull(
    TopBarAction(DenzIcons.Trophy, stringResource(R.string.log_summary), callbacks.onOpenSummary)
        .takeIf { state.outcome != null },
)

@Composable
private fun logOverflow(
    state: LogDetailUiState,
    callbacks: LogCallbacks,
    onNote: () -> Unit,
) = listOfNotNull(
    OverflowAction(stringResource(R.string.workout_note), onNote).takeIf { state.editable },
    OverflowAction(stringResource(R.string.workout_discard), callbacks.onDiscard)
        .takeIf { state.loaded && !state.gone },
)

@Composable
private fun LogActionBar(
    state: LogDetailUiState,
    callbacks: LogCallbacks,
) {
    val saved = state.savedProgramId
    val (label, action) =
        when {
            state.canContinue -> R.string.workout_continue_here to callbacks.onContinueHere
            saved != null -> R.string.workout_open_program to { callbacks.onOpenProgram(saved) }
            state.canSaveAsSession -> R.string.workout_save_as_session to callbacks.onSaveAsSession
            else -> return
        }
    PinnedActionBar {
        Button(onClick = action, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Text(stringResource(label))
        }
    }
}

@Composable
private fun LogNoteSheet(
    edited: String,
    state: LogDetailUiState,
    onNote: (NoteTarget, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val exerciseId = edited.removePrefix(EXERCISE_NOTE)
    val setId = edited.removePrefix(SET_NOTE)
    val target: NoteTarget
    val title: Int
    // Null when what the note belongs to is not there.
    val text: String?
    when {
        edited == WORKOUT_NOTE -> {
            target = NoteTarget.WholeWorkout
            title = R.string.workout_note
            text = state.note.orEmpty()
        }

        edited.startsWith(EXERCISE_NOTE) -> {
            target = NoteTarget.Exercise(exerciseId)
            title = R.string.workout_exercise_note
            text = state.exercises.firstOrNull { it.id == exerciseId }?.let { it.note.orEmpty() }
        }

        else -> {
            target = NoteTarget.OfSet(setId)
            title = R.string.workout_set_note
            text =
                state.exercises
                    .flatMap { it.sets }
                    .firstOrNull { it.id == setId }
                    ?.let { it.note.orEmpty() }
        }
    }
    TextEditorSheet(
        title = stringResource(title),
        label = stringResource(R.string.program_notes),
        initialText = text ?: return,
        maxTypedLength = 4 * NOTES_MAX_CODE_POINTS,
        error = { noteErrorText(it, NOTES_MAX_CODE_POINTS) },
        onTextChange = { onNote(target, it) },
        onDismiss = onDismiss,
        multiline = true,
    )
}

@Composable
internal fun LogNote(
    heading: Int,
    text: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    Column(
        modifier
            .fillMaxWidth()
            .noteAction(onClick)
            .padding(horizontal = 24.dp, vertical = 4.dp),
    ) {
        Text(stringResource(heading), style = MaterialTheme.typography.labelMedium)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
