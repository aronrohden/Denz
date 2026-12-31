package dk.rohden.denz.workout.ui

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

/** The set as one for a screen reader, with what can be done with it among its actions. */
@Composable
internal fun Modifier.setSemantics(
    set: WorkoutSetModel,
    onDetails: () -> Unit,
    onSkip: () -> Unit,
): Modifier {
    val details = stringResource(R.string.workout_reference_details)
    val skip = stringResource(R.string.workout_skip_set)
    return readAsOne(
        listOfNotNull(
            rowAction(details, onDetails).takeIf { set.references != null },
            rowAction(skip, onSkip).takeIf { set.canSkip },
        ),
    )
}

/** [content] takes the modifier that opens the menu to skip the set on a long press, while [enabled]. */
@Composable
internal fun SkipOnLongPress(
    enabled: Boolean,
    onSkip: () -> Unit,
    content: @Composable (Modifier) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Box {
        content(if (enabled) Modifier.onLongPress { menu = true } else Modifier)
        DropdownMenu(expanded = menu && enabled, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.workout_skip_set)) },
                onClick = {
                    menu = false
                    onSkip()
                },
            )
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
