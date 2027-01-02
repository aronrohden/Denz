package dk.rohden.denz.workout.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DragHandle
import dk.rohden.denz.designsystem.ExerciseStatusIcon
import dk.rohden.denz.designsystem.OverflowAction
import dk.rohden.denz.designsystem.ReorderState
import dk.rohden.denz.designsystem.ReorderableItem
import dk.rohden.denz.designsystem.moveActions
import dk.rohden.denz.designsystem.rememberReorderState
import dk.rohden.denz.designsystem.screenReaderActions
import dk.rohden.denz.domain.exercise.ExerciseName

const val EXERCISE_LIST_TAG = "workout_exercise_list"

private const val REORDER_GROUP = "exercises"

/**
 * Every exercise with its status and working sets done, in workout order. A tap on one with sets left makes it
 * current; a tap on a finished one shows its sets. [onLeave] is called when the current exercise is what to show next.
 */
@Composable
internal fun ExerciseList(
    state: WorkoutUiState,
    callbacks: WorkoutCallbacks,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
    editing: String?,
    onToggleSet: (String) -> Unit,
    onLeave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    var announcement by remember { mutableStateOf("") }
    val resources = LocalResources.current
    val listState = rememberLazyListState()
    val reorder = rememberReorderState(listState) { _, ids -> callbacks.onReorder(ids) }
    // A set added or reopened here makes its exercise current.
    val finished =
        callbacks.thenWithSet {
            opened = null
            onLeave()
        }
    val actions =
        RowActions(
            onTap = { exercise ->
                if (exercise.hasPending) {
                    if (exercise.id != state.currentExerciseId) callbacks.onJump(exercise.id)
                    onLeave()
                } else {
                    opened = exercise.id.takeIf { it != opened }
                }
            },
            onDoNow = { exercise ->
                callbacks.onDoNow(exercise.id)
                onLeave()
            },
            onMove = { index, by ->
                val ids = state.exercises.map { it.id }.toMutableList()
                ids.add(index + by, ids.removeAt(index))
                callbacks.onReorder(ids)
                announcement =
                    resources.getString(
                        R.string.workout_moved,
                        state.exercises[index].name?.full ?: resources.getString(R.string.workout_exercise_missing),
                        index + by + 1,
                        ids.size,
                    )
            },
        )
    Column(modifier) {
        Announcement(announcement)
        LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().testTag(EXERCISE_LIST_TAG)) {
            item(key = "heading") {
                Text(
                    text = stringResource(R.string.workout_exercises),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).semantics { heading() },
                )
            }
            reorder.ordered(state.exercises, { it.id }, { REORDER_GROUP }).forEach { exercise ->
                item(key = exercise.id) { MovableRow(reorder, exercise, state, actions, exerciseTitle) }
                if (!exercise.hasPending && exercise.id == opened) {
                    notes(exercise, callbacks.onOpenNote)
                    sets(exercise, state, finished, editing, onToggleSet)
                }
            }
        }
    }
}

private fun WorkoutCallbacks.thenWithSet(then: () -> Unit) =
    copy(
        onAddSet = {
            onAddSet(it)
            then()
        },
        onReopenSet = {
            onReopenSet(it)
            then()
        },
    )

private class RowActions(
    val onTap: (WorkoutExerciseModel) -> Unit,
    val onDoNow: (WorkoutExerciseModel) -> Unit,
    val onMove: (index: Int, by: Int) -> Unit,
)

@Composable
private fun LazyItemScope.MovableRow(
    reorder: ReorderState,
    exercise: WorkoutExerciseModel,
    state: WorkoutUiState,
    actions: RowActions,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
) {
    val index = state.exercises.indexOfFirst { it.id == exercise.id }
    val name = exercise.name?.full ?: stringResource(R.string.workout_exercise_missing)
    ReorderableItem(reorder, exercise.id) { handle ->
        ExerciseRow(
            exercise = exercise,
            current = exercise.id == state.currentExerciseId,
            exerciseTitle = exerciseTitle,
            onClick = { actions.onTap(exercise) },
            onDoNow = { actions.onDoNow(exercise) },
            moves =
                moveActions(
                    canMoveUp = index > 0,
                    canMoveDown = index < state.exercises.lastIndex,
                    onMoveUp = { actions.onMove(index, -1) },
                    onMoveDown = { actions.onMove(index, 1) },
                ),
            dragHandle = { DragHandle(stringResource(R.string.program_reorder, name), handle.padding(end = 4.dp)) },
        )
    }
}

/** Tells a screen reader [text] when it changes, without showing it. */
@Composable
internal fun Announcement(text: String) {
    Box(
        Modifier.size(1.dp).then(
            if (text.isEmpty()) {
                Modifier
            } else {
                Modifier.semantics {
                    liveRegion = LiveRegionMode.Polite
                    contentDescription = text
                }
            },
        ),
    )
}

/** A screen reader reads the part that is tapped as one, which offers [moves]. */
@Composable
private fun ExerciseRow(
    exercise: WorkoutExerciseModel,
    current: Boolean,
    exerciseTitle: @Composable (ExerciseName) -> Unit,
    onClick: () -> Unit,
    onDoNow: () -> Unit,
    moves: List<OverflowAction>,
    dragHandle: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier =
                    Modifier
                        .weight(1f)
                        .clickable(onClick = onClick)
                        .screenReaderActions(moves)
                        .heightIn(min = 48.dp)
                        .padding(start = 16.dp, top = 4.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExerciseStatusIcon(exercise.status, Modifier.size(24.dp))
                Column(Modifier.weight(1f)) {
                    exercise.name?.let { exerciseTitle(it) }
                        ?: Text(
                            stringResource(R.string.workout_exercise_missing),
                            style = MaterialTheme.typography.titleMedium,
                        )
                }
                Text(
                    text =
                        stringResource(
                            R.string.workout_exercise_progress,
                            exercise.completedSets,
                            exercise.workingSets,
                        ),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            dragHandle()
        }
        if (!current && exercise.hasPending && !exercise.readOnly) {
            TextButton(onClick = onDoNow, modifier = Modifier.padding(start = 40.dp)) {
                Text(stringResource(R.string.workout_do_now))
            }
        }
    }
}
