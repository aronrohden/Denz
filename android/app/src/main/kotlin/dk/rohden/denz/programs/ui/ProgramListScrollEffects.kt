package dk.rohden.denz.programs.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState

@Composable
internal fun ProgramListScrollEffects(
    uiState: ProgramUiState,
    listState: LazyListState,
    scrollToPhase: String?,
    onPhaseScroll: () -> Unit,
    scrollToSession: String?,
    onSessionScroll: () -> Unit,
) {
    val currentOnPhaseScroll = rememberUpdatedState(onPhaseScroll)
    val currentOnSessionScroll = rememberUpdatedState(onSessionScroll)
    // The phase's days may not be listed yet, and until then the list can be too short to scroll that far.
    LaunchedEffect(scrollToPhase, uiState.items) {
        val index =
            uiState.items.indexOfFirst { it is ProgramItem.PhaseHeader && it.key == scrollToPhase && it.open }
        if (index >= 0) {
            val before = uiState.itemsBeforePhases
            listState.animateScrollToItem(index + before)
            currentOnPhaseScroll.value()
        }
    }
    LaunchedEffect(scrollToSession, uiState.items) {
        val sessionId = scrollToSession ?: return@LaunchedEffect
        val itemIndex =
            uiState.items.indexOfFirst { item ->
                item is ProgramItem.Day && item.sessions.any { it.id == sessionId }
            }
        if (itemIndex >= 0) {
            val before =
                listOf(
                    !uiState.readOnly,
                    uiState.credit != null,
                    uiState.gyms.isNotEmpty() || uiState.recoveryCount > 0,
                    uiState.timeline.isNotEmpty(),
                ).count { it }
            listState.animateScrollToItem(itemIndex + before)
            currentOnSessionScroll.value()
        }
    }
}
