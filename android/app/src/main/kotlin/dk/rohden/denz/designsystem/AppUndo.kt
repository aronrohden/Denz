package dk.rohden.denz.designsystem

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf

/** An undo of the whole app rather than of one screen, offered by whichever [DenzScaffold] is visible. */
@Immutable
data class AppUndo(
    val prompt: UndoPrompt,
    val onUndo: (Long) -> Unit,
    val onDismiss: (Long) -> Unit,
)

// Provided once above the NavHost, so that no screen has to pass an undo of the whole app down to its scaffold.
@Suppress("CompositionLocalAllowlist")
val LocalAppUndo = compositionLocalOf<AppUndo?> { null }

@Composable
internal fun AppUndoSnackbarEffect(
    undo: AppUndo?,
    hostState: SnackbarHostState,
) = UndoSnackbarEffect(
    undo?.prompt,
    hostState,
    onUndo = { undo?.onUndo?.invoke(it) },
    onDismiss = { undo?.onDismiss?.invoke(it) },
)
