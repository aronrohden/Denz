package dk.rohden.denz.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.width
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** A sheet that opens fully. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DenzBottomSheet(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    dragHandleWidth: Dp = 32.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        // Material's own handle is narrower than a touch target.
        dragHandle = {
            Box(Modifier.width(48.dp), contentAlignment = Alignment.Center) {
                BottomSheetDefaults.DragHandle(width = dragHandleWidth)
            }
        },
        content = content,
    )
}
