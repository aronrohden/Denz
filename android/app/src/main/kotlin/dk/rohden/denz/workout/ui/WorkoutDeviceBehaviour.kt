package dk.rohden.denz.workout.ui

import android.view.HapticFeedbackConstants
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalView

/**
 * Applies this device's workout settings while the screen shows: keeps the screen on, and returns SET DONE with its
 * haptic feedback.
 */
@Composable
internal fun setDoneOnThisDevice(
    state: WorkoutUiState,
    setDone: (String) -> Boolean,
): (String) -> Unit {
    val view = LocalView.current
    if (state.keepScreenOn) {
        DisposableEffect(view) {
            view.keepScreenOn = true
            onDispose { view.keepScreenOn = false }
        }
    }
    val haptics by rememberUpdatedState(state.setDoneHaptics)
    // The same function for as long as the screen shows, so that a logged set does not redraw every row.
    return remember(view, setDone) {
        { setId ->
            if (setDone(setId) && haptics) view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        }
    }
}
