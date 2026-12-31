package dk.rohden.denz.designsystem

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberStandardBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.launch

/**
 * A full-width sheet over [content] that peeks by [peekHeight] and expands over all of it on a swipe up. A swipe
 * down or back collapses it. [content] is given the room the peek takes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeekSheetScaffold(
    peekHeight: Dp,
    sheetContent: @Composable (PeekSheet) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (PaddingValues) -> Unit,
) {
    val state = rememberStandardBottomSheetState()
    val scope = rememberCoroutineScope()
    val sheet =
        PeekSheet(
            expanded = state.targetValue == SheetValue.Expanded,
            expand = { scope.launch { state.expand() } },
            collapse = { scope.launch { state.partialExpand() } },
        )
    BackHandler(enabled = sheet.expanded, onBack = sheet.collapse)
    BottomSheetScaffold(
        sheetContent = { sheetContent(sheet) },
        modifier = modifier.clipToBounds(),
        scaffoldState = rememberBottomSheetScaffoldState(state),
        sheetPeekHeight = peekHeight,
        sheetMaxWidth = Dp.Unspecified,
        sheetDragHandle = null,
        content = content,
    )
}
