package dk.rohden.denz.designsystem

import androidx.annotation.StringRes
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.res.stringResource

/** A message of the whole app rather than of one screen, shown by whichever [DenzScaffold] is visible. */
@Immutable
data class AppMessage(
    @StringRes val message: Int,
    val onShown: () -> Unit,
)

@Suppress("CompositionLocalAllowlist")
val LocalAppMessage = compositionLocalOf<AppMessage?> { null }

@Composable
internal fun AppMessageSnackbarEffect(
    appMessage: AppMessage?,
    hostState: SnackbarHostState,
) {
    val text = appMessage?.let { stringResource(it.message) }
    val currentMessage by rememberUpdatedState(appMessage)
    LaunchedEffect(text) {
        if (text == null) return@LaunchedEffect
        hostState.showSnackbar(text, duration = SnackbarDuration.Long)
        currentMessage?.onShown?.invoke()
    }
}
