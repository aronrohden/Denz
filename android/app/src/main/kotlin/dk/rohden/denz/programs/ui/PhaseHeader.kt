package dk.rohden.denz.programs.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.ItemMenu
import dk.rohden.denz.designsystem.OverflowAction
import dk.rohden.denz.designsystem.moveActions
import dk.rohden.denz.designsystem.screenReaderActions
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.schedule.PhaseActionAvailability
import dk.rohden.denz.domain.schedule.SchedulePhaseAction

@Composable
internal fun PhaseHeader(
    phase: ProgramItem.PhaseHeader,
    callbacks: PhaseCallbacks,
    onShare: (String) -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
) {
    val name = phaseName(phase.name, phase.number)
    val moves =
        moveActions(!readOnly && phase.canMoveUp, !readOnly && phase.canMoveDown, { callbacks.onMoveUp(phase.key) }) {
            callbacks.onMoveDown(phase.key)
        }
    val settings =
        OverflowAction(stringResource(R.string.program_phase_settings)) { callbacks.onSettingsOpen(phase.key) }
    val share = OverflowAction(stringResource(R.string.action_share)) { onShare(phase.key) }
    val duplicate = OverflowAction(stringResource(R.string.action_duplicate)) { callbacks.onDuplicate(phase.key) }
    val delete = OverflowAction(stringResource(R.string.action_delete)) { callbacks.onDelete(phase.key) }
    val menu =
        listOf(settings, share) + moves + phaseScheduleActions(phase, callbacks) +
            listOfNotNull(duplicate.takeIf { phase.canDuplicate }, delete.takeIf { phase.canDelete })
    val state = stringResource(if (phase.open) R.string.program_phase_open else R.string.program_phase_folded)
    Row(
        modifier.fillMaxWidth().padding(end = 12.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .clickable(role = Role.Button) { callbacks.onToggle(phase.key) }
                .semantics {
                    heading()
                    stateDescription = state
                }.screenReaderActions(moves)
                .padding(start = 24.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = phaseSummary(phase),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                painter = painterResource((if (phase.open) DenzIcons.Fold else DenzIcons.Unfold).drawable),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!readOnly) ItemMenu(stringResource(R.string.item_actions, name), menu)
    }
}

@Composable
private fun phaseScheduleActions(
    phase: ProgramItem.PhaseHeader,
    callbacks: PhaseCallbacks,
): List<OverflowAction> =
    listOfNotNull(
        OverflowAction(stringResource(R.string.program_end_phase)) {
            callbacks.onScheduleAction(phase.key, SchedulePhaseAction.END)
        }.takeIf { phase.canEnd },
        OverflowAction(stringResource(R.string.program_skip_phase)) {
            callbacks.onScheduleAction(phase.key, SchedulePhaseAction.SKIP)
        }.takeIf { phase.canSkip },
        OverflowAction(stringResource(R.string.program_repeat_phase)) {
            callbacks.onScheduleAction(phase.key, SchedulePhaseAction.REPEAT)
        }.takeIf { phase.canRepeat },
    )

@Composable
internal fun phaseActionOverflowActions(
    phaseId: String,
    availability: PhaseActionAvailability,
    callbacks: ProgramCallbacks,
): List<OverflowAction> =
    listOfNotNull(
        OverflowAction(stringResource(R.string.program_end_phase)) {
            callbacks.onScheduleAction(phaseId, SchedulePhaseAction.END)
        }.takeIf { availability.canEnd },
        OverflowAction(stringResource(R.string.program_skip_phase)) {
            callbacks.onScheduleAction(phaseId, SchedulePhaseAction.SKIP)
        }.takeIf { availability.canSkip },
        OverflowAction(stringResource(R.string.program_repeat_phase)) {
            callbacks.onScheduleAction(phaseId, SchedulePhaseAction.REPEAT)
        }.takeIf { availability.canRepeat },
    )

/** How long a phase runs, with [days] counting its repeats. */
@Composable
internal fun lengthSummary(
    length: PhaseLength,
    days: Int,
): String {
    val dayCount = pluralStringResource(R.plurals.program_days, days, days)
    return when (length) {
        PhaseLength.Once -> {
            joined(stringResource(R.string.program_length_once), dayCount)
        }

        is PhaseLength.Repeat -> {
            val count = length.count ?: 1
            joined(pluralStringResource(R.plurals.program_repeats_times, count, count), dayCount)
        }

        PhaseLength.Forever -> {
            stringResource(R.string.program_repeats_forever)
        }

        is PhaseLength.Unknown -> {
            stringResource(R.string.program_length_unknown)
        }
    }
}

@Composable
private fun phaseSummary(phase: ProgramItem.PhaseHeader): String {
    val trainingDays =
        pluralStringResource(R.plurals.program_training_days, phase.trainingDays, phase.trainingDays)
    val summary = joined(lengthSummary(phase.length, phase.days), trainingDays)
    if (phase.gapDays <= 0) return summary
    return joined(summary, pluralStringResource(R.plurals.program_break_days, phase.gapDays, phase.gapDays))
}

@Composable
private fun joined(
    first: String,
    second: String,
): String = stringResource(R.string.program_joined, first, second)
