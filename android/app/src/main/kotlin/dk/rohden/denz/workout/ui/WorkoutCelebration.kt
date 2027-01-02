package dk.rohden.denz.workout.ui

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dk.rohden.denz.records.ui.recordAnnouncement

/** What lies over the content: the celebration of a new record and what a screen reader is told. */
@Composable
internal fun BoxScope.RecordOverlays(
    state: WorkoutUiState,
    badge: CelebratedBadge,
    onEnd: (Long) -> Unit,
) {
    CelebrateNewRecord(state, badge, onEnd)
    BriefBadge(state.pbCelebration, badge, Modifier.align(Alignment.TopCenter))
    WorkoutAnnouncers(state)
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
