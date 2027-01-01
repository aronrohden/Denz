package dk.rohden.denz.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

private const val MAX_TOOLTIP_ACTIONS = 3
private const val MAX_TOOLTIP_REASON_LENGTH = 120
const val DETAIL_SHEET_TAG = "pill_detail_sheet"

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
    forceSheet: Boolean = false,
    maxTooltipActions: Int = MAX_TOOLTIP_ACTIONS,
    /** Shown below the reason. Force the sheet when it is too long for a tooltip. */
    details: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    if (visible) KeepListItem()
    if (forceSheet || detail.needsSheet(maxTooltipActions)) {
        Box(modifier) { content() }
        if (visible) DetailSheet(detail, details, onDismiss)
    } else {
        DetailTooltip(detail, details, visible, onDismiss, modifier, content)
    }
}

private fun PillDetail.needsSheet(maxTooltipActions: Int): Boolean =
    actions.size > maxTooltipActions || reason.length > MAX_TOOLTIP_REASON_LENGTH

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailSheet(
    detail: PillDetail,
    details: (@Composable () -> Unit)?,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        dragHandle = { BottomSheetDefaults.DragHandle(width = 48.dp) },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .testTag(DETAIL_SHEET_TAG)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 8.dp),
        ) {
            Text(detail.title, style = MaterialTheme.typography.titleLarge)
            detail.reason.split("\n\n").filter { it.isNotEmpty() }.forEach { reason ->
                Text(reason, style = MaterialTheme.typography.bodyLarge)
            }
            details?.invoke()
            detail.actions.forEach { action ->
                TextButton(
                    onClick = {
                        onDismiss()
                        action.onClick()
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(action.label) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailTooltip(
    detail: PillDetail,
    details: (@Composable () -> Unit)?,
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
                    FlowRow {
                        detail.actions.forEach { action ->
                            TextButton(
                                onClick = {
                                    onDismiss()
                                    action.onClick()
                                },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) { Text(action.label) }
                        }
                    }
                },
            ) {
                Column {
                    if (detail.reason.isNotEmpty()) Text(detail.reason)
                    details?.invoke()
                }
            }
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
