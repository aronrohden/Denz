package dk.rohden.denz.recovery.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzBottomSheet
import dk.rohden.denz.designsystem.KeepListItem
import dk.rohden.denz.designsystem.PreferenceChoice
import dk.rohden.denz.designsystem.PreferenceChoiceOption
import dk.rohden.denz.domain.recovery.RecoveryMode

const val MOVE_DAY_SHEET_TAG = "recovery_move_day_sheet"
const val CONFLICT_LIST_SHEET_TAG = "recovery_conflict_list_sheet"
const val REFUSAL_SHEET_TAG = "recovery_refusal_sheet"

@Immutable
data class RefusalUiState(
    val id: Long,
    val conflict: RecoveryConflictDetail,
    val recoveryMode: RecoveryMode,
)

@Immutable
data class MoveDayPosition(
    val number: Int,
    val orderedDayIds: List<String>,
    val clearsConflict: Boolean? = null,
    val unavailable: Boolean = false,
)

@Immutable
data class MoveDaySheetState(
    val calculationId: Long,
    val dayId: String,
    val dayNumber: Int,
    val positions: List<MoveDayPosition>,
)

@Composable
fun MoveDaySheet(
    state: MoveDaySheetState,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onChoose: (MoveDayPosition) -> Unit = {},
) {
    KeepListItem()
    DenzBottomSheet(
        onDismiss = onDismiss,
        modifier = modifier,
        dragHandleWidth = 48.dp,
    ) {
        Column(
            Modifier
                .testTag(MOVE_DAY_SHEET_TAG)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val day = stringResource(R.string.program_day, state.dayNumber)
            Text(stringResource(R.string.recovery_move_day_title, day), style = MaterialTheme.typography.titleLarge)
            state.positions.forEach { position ->
                val status =
                    when {
                        position.unavailable -> stringResource(R.string.recovery_position_unavailable)
                        position.clearsConflict == true -> stringResource(R.string.recovery_position_clears)
                        position.clearsConflict == false -> stringResource(R.string.recovery_position_still_conflicts)
                        else -> stringResource(R.string.recovery_position_checking)
                    }
                val day = stringResource(R.string.recovery_move_day_position, position.number)
                val description = stringResource(R.string.recovery_move_day_position_description, day, status)
                TextButton(
                    onClick = { onChoose(position) },
                    enabled = position.clearsConflict != null && !position.unavailable,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .semantics { contentDescription = description },
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        Text(day)
                        Text(status, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@Composable
fun RefusalSheet(
    state: RefusalUiState,
    onDismiss: (Long) -> Unit,
    onChangeRecovery: (String) -> Unit,
    onRecoveryModeSelect: (Long, RecoveryMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    KeepListItem()
    val reason = recoveryConflictReason(state.conflict)
    val announcement = stringResource(R.string.recovery_refusal_announcement, reason)
    DenzBottomSheet(
        onDismiss = { onDismiss(state.id) },
        modifier = modifier,
        dragHandleWidth = 48.dp,
    ) {
        Column(
            Modifier
                .testTag(REFUSAL_SHEET_TAG)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.recovery_refusal_title),
                style = MaterialTheme.typography.titleLarge,
                modifier =
                    Modifier.semantics {
                        heading()
                        liveRegion = LiveRegionMode.Polite
                        contentDescription = announcement
                    },
            )
            Text(reason, style = MaterialTheme.typography.bodyLarge)
            TextButton(
                onClick = {
                    onDismiss(state.id)
                    onChangeRecovery(state.conflict.muscleId)
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.recovery_change))
            }
            RefusalRecoveryModeChoice(state.recoveryMode) { onRecoveryModeSelect(state.id, it) }
        }
    }
}

@Composable
private fun RefusalRecoveryModeChoice(
    selected: RecoveryMode,
    onSelect: (RecoveryMode) -> Unit,
) {
    PreferenceChoice(
        title = stringResource(R.string.settings_recovery_mode),
        selected = selected,
        choices =
            listOf(
                PreferenceChoiceOption(
                    RecoveryMode.OFF,
                    stringResource(R.string.settings_recovery_mode_off),
                    stringResource(R.string.settings_recovery_mode_off_supporting),
                ),
                PreferenceChoiceOption(
                    RecoveryMode.WARN,
                    stringResource(R.string.settings_recovery_mode_warn),
                    stringResource(R.string.settings_recovery_mode_warn_supporting),
                ),
                PreferenceChoiceOption(
                    RecoveryMode.REFUSE,
                    stringResource(R.string.settings_recovery_mode_refuse),
                    stringResource(R.string.settings_recovery_mode_refuse_supporting),
                ),
            ),
        onSelect = onSelect,
        modifier = Modifier.fillMaxWidth(),
        stackWhenNarrow = true,
    )
}

@Composable
fun ConflictListSheet(
    warnings: List<RecoveryWarningRow>,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onSelect: (RecoveryWarningRow) -> Unit = {},
) {
    KeepListItem()
    DenzBottomSheet(
        onDismiss = onDismiss,
        modifier = modifier,
        dragHandleWidth = 48.dp,
    ) {
        LazyColumn(
            Modifier
                .testTag(CONFLICT_LIST_SHEET_TAG)
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Text(stringResource(R.string.recovery_conflict_list_title), style = MaterialTheme.typography.titleLarge)
            }
            items(warnings, key = { it.sessionId }) { warning ->
                val session =
                    warning.sessionName ?: stringResource(R.string.program_session, warning.sessionNumber)
                val day = stringResource(R.string.program_day, warning.dayNumber)
                val phase =
                    warning.phaseName ?: stringResource(R.string.program_phase, warning.phaseNumber)
                TextButton(
                    onClick = {
                        onDismiss()
                        onSelect(warning)
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        Text(
                            stringResource(R.string.recovery_warning_row, session, day, phase),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        warning.conflicts.forEach { conflict ->
                            Text(recoveryConflictReason(conflict), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}
