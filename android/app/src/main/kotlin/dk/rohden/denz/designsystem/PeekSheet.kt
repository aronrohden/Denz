package dk.rohden.denz.designsystem

import androidx.compose.runtime.Immutable

/** The sheet of a [PeekSheetScaffold] as its content sees it. */
@Immutable
data class PeekSheet(
    val expanded: Boolean,
    val expand: () -> Unit,
    val collapse: () -> Unit,
)
