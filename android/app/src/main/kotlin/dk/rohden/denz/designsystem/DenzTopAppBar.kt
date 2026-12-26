package dk.rohden.denz.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dk.rohden.denz.R

private const val VISIBLE_ACTION_SLOTS = 2

data class TopBarAction(
    val icon: DenzIcons,
    val label: String,
    val onClick: () -> Unit,
)

/** An entry that is always in the overflow menu. */
data class OverflowAction(
    val label: String,
    val onClick: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DenzTopAppBar(
    title: String,
    scrollBehavior: TopAppBarScrollBehavior,
    modifier: Modifier = Modifier,
    navigationIcon: @Composable () -> Unit = {},
    actions: List<TopBarAction> = emptyList(),
    overflowActions: List<OverflowAction> = emptyList(),
) {
    TopAppBar(
        title = {
            Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        },
        modifier = modifier,
        navigationIcon = navigationIcon,
        actions = {
            actions.take(VISIBLE_ACTION_SLOTS).forEach { DenzIconButton(it.icon.drawable, it.label, it.onClick) }
            val overflow =
                actions.drop(VISIBLE_ACTION_SLOTS).map { OverflowAction(it.label, it.onClick) } + overflowActions
            if (overflow.isNotEmpty()) OverflowMenu(overflow)
        },
        scrollBehavior = scrollBehavior,
    )
}

@Composable
private fun OverflowMenu(actions: List<OverflowAction>) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        DenzIconButton(
            icon = DenzIcons.MoreOptions.drawable,
            label = stringResource(R.string.action_more_options),
            onClick = { expanded = true },
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            actions.forEach { action ->
                DropdownMenuItem(
                    text = { Text(action.label) },
                    onClick = {
                        expanded = false
                        action.onClick()
                    },
                )
            }
        }
    }
}
