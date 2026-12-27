package dk.rohden.denz.programs.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.domain.program.PhaseLength

/** An entry of a phase's actions. */
private class PhaseAction(
    val label: String,
    val run: () -> Unit,
)

@Composable
internal fun PhaseHeader(
    phase: ProgramItem.PhaseHeader,
    callbacks: PhaseCallbacks,
    modifier: Modifier = Modifier,
) {
    val name = phaseName(phase.name, phase.number)
    val moveUp = PhaseAction(stringResource(R.string.action_move_up)) { callbacks.onMoveUp(phase.key) }
    val moveDown = PhaseAction(stringResource(R.string.action_move_down)) { callbacks.onMoveDown(phase.key) }
    val moves = listOfNotNull(moveUp.takeIf { phase.canMoveUp }, moveDown.takeIf { phase.canMoveDown })
    val settings =
        PhaseAction(stringResource(R.string.program_phase_settings)) { callbacks.onSettingsOpen(phase.key) }
    val duplicate = PhaseAction(stringResource(R.string.action_duplicate)) { callbacks.onDuplicate(phase.key) }
    val delete = PhaseAction(stringResource(R.string.action_delete)) { callbacks.onDelete(phase.key) }
    val menu =
        listOf(settings) + moves +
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
                    customActions =
                        moves.map { action ->
                            CustomAccessibilityAction(action.label) {
                                action.run()
                                true
                            }
                        }
                }.padding(start = 24.dp, top = 8.dp, bottom = 8.dp),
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
        PhaseMenu(stringResource(R.string.item_actions, name), menu)
    }
}

@Composable
private fun PhaseMenu(
    label: String,
    actions: List<PhaseAction>,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        DenzIconButton(icon = DenzIcons.MoreOptions.drawable, label = label, onClick = { open = true })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            actions.forEach { action ->
                DropdownMenuItem(
                    text = { Text(action.label) },
                    onClick = {
                        open = false
                        action.run()
                    },
                )
            }
        }
    }
}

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
