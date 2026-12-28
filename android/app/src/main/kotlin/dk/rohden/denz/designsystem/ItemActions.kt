package dk.rohden.denz.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import dk.rohden.denz.R

/** Move up and Move down of a reorderable item, each only where the item can go. */
@Composable
fun moveActions(
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
): List<OverflowAction> {
    val up = OverflowAction(stringResource(R.string.action_move_up), onMoveUp)
    val down = OverflowAction(stringResource(R.string.action_move_down), onMoveDown)
    return listOfNotNull(up.takeIf { canMoveUp }, down.takeIf { canMoveDown })
}

/** Offers [actions] on the item to screen readers. */
fun Modifier.screenReaderActions(actions: List<OverflowAction>): Modifier =
    semantics {
        customActions =
            actions.map { action ->
                CustomAccessibilityAction(action.label) {
                    action.onClick()
                    true
                }
            }
    }

/** Whether the menu of an item is open, for an item that also opens it in another way. */
@Stable
class ItemMenuState {
    var open by mutableStateOf(false)
}

/** The overflow button of one item in a list, named [label], with its [actions]. */
@Composable
fun ItemMenu(
    label: String,
    actions: List<OverflowAction>,
    modifier: Modifier = Modifier,
    state: ItemMenuState = remember { ItemMenuState() },
) = DeferredItemMenu(label, modifier, state) { actions }

/** An [ItemMenu] whose [actions] are made only while it is open, for lists with many items. */
@Composable
fun DeferredItemMenu(
    label: String,
    modifier: Modifier = Modifier,
    state: ItemMenuState = remember { ItemMenuState() },
    actions: @Composable () -> List<OverflowAction>,
) {
    Box(modifier) {
        DenzIconButton(icon = DenzIcons.MoreOptions.drawable, label = label, onClick = { state.open = true })
        if (state.open) KeepListItem()
        DropdownMenu(expanded = state.open, onDismissRequest = { state.open = false }) {
            actions().forEach { action ->
                DropdownMenuItem(
                    text = { Text(action.label) },
                    onClick = {
                        state.open = false
                        action.onClick()
                    },
                )
            }
        }
    }
}
