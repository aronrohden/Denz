package dk.rohden.denz.programs.ui

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import dk.rohden.denz.designsystem.ReorderState
import dk.rohden.denz.designsystem.ReorderableItem
import dk.rohden.denz.recovery.ui.RecoveryWarningRow

private const val TIMELINE_KEY = "timeline"

internal fun LazyListScope.programItems(
    uiState: ProgramUiState,
    callbacks: ProgramCallbacks,
    items: List<ProgramItem>,
    reorder: ReorderState,
    onOpenSession: (String) -> Unit,
    onChangeRecovery: (String) -> Unit,
    onRecoveryWarning: (RecoveryWarningRow) -> Unit,
    onSelectPhase: (String) -> Unit,
) {
    nameItem(uiState, callbacks)
    creditItem(uiState.credit)
    gymItem(uiState, onRecoveryWarning)
    if (uiState.timeline.isNotEmpty()) {
        item(key = TIMELINE_KEY, contentType = TIMELINE_KEY) {
            PhaseTimeline(phases = uiState.timeline, onSelect = onSelectPhase)
        }
    }
    items(items, key = ProgramItem::key, contentType = { it::class }) { item ->
        when (item) {
            is ProgramItem.PhaseHeader -> {
                PhaseHeader(
                    item,
                    callbacks.phases,
                    onShare = callbacks.onShare,
                    readOnly = uiState.readOnly,
                )
            }

            is ProgramItem.Day -> {
                ReorderableItem(reorder, item.key) { handle ->
                    DayRow(
                        item,
                        callbacks,
                        onOpenSession,
                        onChangeRecovery,
                        handleModifier = handle,
                        readOnly = uiState.readOnly,
                    )
                }
            }

            is ProgramItem.AddDay -> {
                AddDayRow(item, callbacks.days)
            }
        }
    }
}
