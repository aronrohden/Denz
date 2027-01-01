package dk.rohden.denz.summary.ui

import android.view.HapticFeedbackConstants
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import dk.rohden.denz.designsystem.theme.DenzMotion
import dk.rohden.denz.records.ui.Celebration
import dk.rohden.denz.records.ui.rememberCelebration

/** The one celebration of the victories, with its haptic. It tells [onStart] so that it never comes back. */
@Composable
internal fun rememberSummaryCelebration(
    state: SummaryUiState,
    onStart: () -> Unit,
): Celebration {
    val view = LocalView.current
    val haptics by rememberUpdatedState(state.setDoneHaptics)
    val start by rememberUpdatedState(onStart)
    var played by remember { mutableStateOf(false) }
    LaunchedEffect(state.celebrate) {
        if (!state.celebrate) return@LaunchedEffect
        played = true
        if (haptics) view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        start()
    }
    return rememberCelebration(
        playing = played || state.celebrate,
        pulseInMillis = DenzMotion.CELEBRATION_MILLIS,
        pulseOutMillis = DenzMotion.CELEBRATION_SETTLE_MILLIS,
    )
}
