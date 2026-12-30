package dk.rohden.denz.designsystem

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R

@Composable
internal fun UndoSnackbarEffect(
    prompt: UndoPrompt?,
    hostState: SnackbarHostState,
    onUndo: (Long) -> Unit,
    onDismiss: (Long) -> Unit,
) {
    val message =
        prompt?.let {
            val suffix = it.suffix?.let { added -> stringResource(added.text, *added.args.toTypedArray()) }
            stringResource(it.message, it.subject) + suffix.orEmpty()
        }
    val actionLabel = stringResource(R.string.action_undo)
    val currentOnUndo by rememberUpdatedState(onUndo)
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    LaunchedEffect(prompt, message) {
        if (prompt == null || message == null) return@LaunchedEffect
        when (hostState.showSnackbar(message, actionLabel, duration = SnackbarDuration.Long)) {
            SnackbarResult.ActionPerformed -> currentOnUndo(prompt.id)
            SnackbarResult.Dismissed -> currentOnDismiss(prompt.id)
        }
    }
}
