package dk.rohden.denz.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RichTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private const val MAX_TOOLTIP_ACTIONS = 2
private const val MAX_TOOLTIP_REASON_LENGTH = 120

data class DetailAction(
    val label: String,
    val onClick: () -> Unit,
)

data class PillDetail(
    val title: String,
    val reason: String,
    val actions: List<DetailAction> = emptyList(),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailPopup(
    detail: PillDetail,
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (visible) KeepListItem()
    if (detail.needsSheet()) {
        Box(modifier) { content() }
        if (visible) DetailSheet(detail, onDismiss)
    } else {
        DetailTooltip(detail, visible, onDismiss, modifier, content)
    }
}

private fun PillDetail.needsSheet(): Boolean =
    actions.size > MAX_TOOLTIP_ACTIONS || reason.length > MAX_TOOLTIP_REASON_LENGTH

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailSheet(
    detail: PillDetail,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
            Text(detail.title, style = MaterialTheme.typography.titleLarge)
            Text(detail.reason, style = MaterialTheme.typography.bodyLarge)
            detail.actions.forEach { action ->
                TextButton(onClick = {
                    onDismiss()
                    action.onClick()
                }) { Text(action.label) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailTooltip(
    detail: PillDetail,
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val state = rememberTooltipState(isPersistent = true)
    LaunchedEffect(visible) { if (visible) state.show() else state.dismiss() }
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = {
            RichTooltip(
                title = { Text(detail.title) },
                action = {
                    Row {
                        detail.actions.forEach { action ->
                            TextButton(onClick = {
                                onDismiss()
                                action.onClick()
                            }) { Text(action.label) }
                        }
                    }
                },
            ) { Text(detail.reason) }
        },
        state = state,
        modifier = modifier,
        onDismissRequest = onDismiss,
        focusable = true,
        enableUserInput = false,
        hasAction = detail.actions.isNotEmpty(),
        content = content,
    )
}
