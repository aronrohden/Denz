package dk.rohden.denz.workout.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

/** Calls [onShow] each time the screen is shown, and [onHide] when it no longer is. */
@Composable
internal fun FollowVisibility(
    onShow: () -> Unit,
    onHide: () -> Unit,
) {
    val show by rememberUpdatedState(onShow)
    val hide by rememberUpdatedState(onHide)
    LifecycleEventEffect(Lifecycle.Event.ON_START) { show() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { hide() }
    DisposableEffect(Unit) { onDispose { hide() } }
}
