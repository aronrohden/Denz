package dk.rohden.denz.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.layout.LocalPinnableContainer

/**
 * Keeps the item of a lazy list this is in composed while this is shown. A popup is composed in the item that opens
 * it, and the tap that opens it also brings the bars back, which can move the item out of the list's sight. Without
 * this the popup would close at once.
 */
@Composable
fun KeepListItem() {
    val item = LocalPinnableContainer.current
    DisposableEffect(item) {
        val pinned = item?.pin()
        onDispose { pinned?.release() }
    }
}
