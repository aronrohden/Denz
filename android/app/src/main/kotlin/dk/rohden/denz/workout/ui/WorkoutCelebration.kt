package dk.rohden.denz.workout.ui

import android.view.HapticFeedbackConstants
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalView
import dk.rohden.denz.designsystem.theme.DenzMotion
import dk.rohden.denz.records.ui.recordAnnouncement
import kotlinx.coroutines.delay

/** Gives the extra haptic of a new record and, once its celebration is over, ends it. */
@Composable
internal fun CelebrateOnThisDevice(
    state: WorkoutUiState,
    onEnd: (Long) -> Unit,
) {
    val view = LocalView.current
    val haptics by rememberUpdatedState(state.setDoneHaptics)
    val end by rememberUpdatedState(onEnd)
    val id = state.pbCelebration?.id
    LaunchedEffect(id) {
        if (id == null) return@LaunchedEffect
        if (haptics) view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        delay((DenzMotion.CELEBRATION_MILLIS + DenzMotion.CELEBRATION_SETTLE_MILLIS).toLong())
        end(id)
    }
}

/**
 * What the screen tells a screen reader without showing it. A new record is announced here also when its set is no
 * longer shown, as when the next exercise is.
 */
@Composable
internal fun WorkoutAnnouncers(state: WorkoutUiState) {
    RestAnnouncer(state.rest)
    Announcement(state.pbCelebration?.let { recordAnnouncement(it.record, it.convention, state.units) }.orEmpty())
}
