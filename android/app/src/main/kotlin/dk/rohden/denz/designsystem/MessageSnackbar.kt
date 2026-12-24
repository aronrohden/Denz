package dk.rohden.denz.designsystem

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.res.stringResource

/** Shows a pending message and reports it handled, so it survives rotation until then. */
@Composable
internal fun MessageSnackbarEffect(
    prompt: MessagePrompt?,
    hostState: SnackbarHostState,
    onAction: (Long) -> Unit,
    onDismiss: (Long) -> Unit,
) {
    val message = prompt?.let { stringResource(it.message) }
    val actionLabel = prompt?.action?.let { stringResource(it) }
    val currentOnAction by rememberUpdatedState(onAction)
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    LaunchedEffect(prompt?.id) {
        if (prompt == null || message == null) return@LaunchedEffect
        when (hostState.showSnackbar(message, actionLabel, duration = SnackbarDuration.Long)) {
            SnackbarResult.ActionPerformed -> currentOnAction(prompt.id)
            SnackbarResult.Dismissed -> currentOnDismiss(prompt.id)
        }
    }
}
