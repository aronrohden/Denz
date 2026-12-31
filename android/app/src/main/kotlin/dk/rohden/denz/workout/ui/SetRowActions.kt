package dk.rohden.denz.workout.ui

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.OverflowAction

/** What a long press on the set offers. */
@Composable
internal fun setActions(
    set: WorkoutSetModel,
    actions: SetActions,
): List<OverflowAction> =
    listOfNotNull(
        OverflowAction(stringResource(R.string.workout_skip_set)) { actions.onSkip(set.id) }.takeIf { set.canSkip },
        OverflowAction(
            stringResource(if (set.note == null) R.string.workout_add_note else R.string.workout_edit_note),
        ) { actions.onNote(set.id) }.takeIf { set.canNote },
        OverflowAction(
            stringResource(R.string.workout_remove_set),
        ) { actions.onRemove(set.id) }.takeIf { set.canRemove },
    )

/** The set as one for a screen reader, with what can be done with it among its actions. */
@Composable
internal fun Modifier.setSemantics(
    set: WorkoutSetModel,
    onDetails: () -> Unit,
    menu: List<OverflowAction>,
): Modifier {
    val details = stringResource(R.string.workout_reference_details)
    return readAsOne(
        listOfNotNull(rowAction(details, onDetails).takeIf { set.references != null }) +
            menu.map { rowAction(it.label, it.onClick) },
    )
}

/** [content] takes the modifier for a tap, with [onClick], and for the long press that opens [actions]. */
@Composable
internal fun SetMenu(
    actions: List<OverflowAction>,
    onClick: (() -> Unit)?,
    content: @Composable (Modifier) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val open = { menu = true }.takeIf { actions.isNotEmpty() }
    Box {
        content(
            when {
                onClick != null -> Modifier.combinedClickable(onLongClick = open, onClick = onClick)
                open != null -> Modifier.onLongPress(open)
                else -> Modifier
            },
        )
        DropdownMenu(expanded = menu && actions.isNotEmpty(), onDismissRequest = { menu = false }) {
            actions.forEach { action ->
                DropdownMenuItem(
                    text = { Text(action.label) },
                    onClick = {
                        menu = false
                        action.onClick()
                    },
                )
            }
        }
    }
}

/** One node for a screen reader, which finds what can be done with the set among its actions. */
private fun Modifier.readAsOne(actions: List<CustomAccessibilityAction>): Modifier =
    semantics(mergeDescendants = true) {
        if (actions.isNotEmpty()) customActions = actions
    }

private fun rowAction(
    label: String,
    perform: () -> Unit,
) = CustomAccessibilityAction(label) {
    perform()
    true
}

/** A long press without its own semantics, so that the row stays one with no click to announce. */
@Composable
private fun Modifier.onLongPress(perform: () -> Unit): Modifier {
    val action by rememberUpdatedState(perform)
    return pointerInput(Unit) { detectTapGestures(onLongPress = { action() }) }
}

@Composable
internal fun ReopenButton(
    visible: Boolean,
    onReopen: () -> Unit,
) {
    if (!visible) return
    TextButton(onClick = onReopen, modifier = Modifier.padding(start = 48.dp)) {
        Text(stringResource(R.string.workout_reopen))
    }
}
