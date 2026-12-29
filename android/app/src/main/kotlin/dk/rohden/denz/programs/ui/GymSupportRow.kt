package dk.rohden.denz.programs.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R
import dk.rohden.denz.data.gym.GymSupportReader
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.FitnessMeaning
import dk.rohden.denz.designsystem.PillDetail
import dk.rohden.denz.designsystem.PillRow
import dk.rohden.denz.designsystem.PillSpec
import dk.rohden.denz.domain.gym.Support
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.RequiredEquipment
import dk.rohden.denz.recovery.ui.ConflictListSheet
import dk.rohden.denz.recovery.ui.RecoveryWarningRow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull

/** Which gyms have the equipment of the latest of [programs]. The gym that stands in when there is none is left out. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun gymItems(
    programs: Flow<Program?>,
    reader: GymSupportReader,
): Flow<List<GymItem>> =
    programs
        .mapNotNull { it?.let(RequiredEquipment::of) }
        .distinctUntilChanged()
        .flatMapLatest { equipment ->
            reader.observe(equipment.keys).map { gyms ->
                gyms.mapNotNull { gym ->
                    val missing = (gym.support as? Support.Missing)?.equipmentIds.orEmpty()
                    gym.gymId?.let { GymItem(it, gym.name.orEmpty(), missing.mapNotNull(equipment::get)) }
                }
            }
        }

/** One pill for each gym, which says whether the program can be trained there. */
@Composable
internal fun GymSupportRow(
    gyms: List<GymItem>,
    modifier: Modifier = Modifier,
    recoveryCount: Int = 0,
    recoveryWarnings: List<RecoveryWarningRow> = emptyList(),
    onSelectRecoveryWarning: (RecoveryWarningRow) -> Unit = {},
) {
    var warningsVisible by remember { mutableStateOf(false) }
    val warningPill =
        if (recoveryCount == 0) {
            null
        } else {
            val label = pluralStringResource(R.plurals.recovery_warning_count, recoveryCount, recoveryCount)
            PillSpec(
                meaning = FitnessMeaning.Missed,
                icon = DenzIcons.Warning,
                name = stringResource(R.string.recovery_warning_label),
                detail = PillDetail(stringResource(R.string.recovery_warning_label), label),
                text = label,
                description = label,
                onClick = { warningsVisible = true },
            )
        }
    val gymPills =
        gyms.map { gym ->
            if (gym.missing.isEmpty()) {
                PillSpec(
                    meaning = FitnessMeaning.GoalAchieved,
                    icon = DenzIcons.StatusGoalAchieved,
                    name = gym.name,
                    detail = PillDetail(gym.name, stringResource(R.string.program_gym_supported_reason)),
                    text = gym.name,
                    description = stringResource(R.string.program_gym_supported, gym.name),
                )
            } else {
                val missing = gym.missing.joinToString(", ")
                PillSpec(
                    meaning = FitnessMeaning.Missed,
                    icon = DenzIcons.Warning,
                    name = gym.name,
                    detail = PillDetail(gym.name, stringResource(R.string.program_gym_missing_reason, missing)),
                    text = stringResource(R.string.program_gym_missing_text, gym.name, missing),
                    description = stringResource(R.string.program_gym_missing, gym.name, missing),
                )
            }
        }
    // First, as only the pills that fit are shown and the others can be many gyms.
    val pills = listOfNotNull(warningPill) + gymPills
    PillRow(pills, modifier)
    if (warningsVisible) {
        ConflictListSheet(
            warnings = recoveryWarnings,
            onDismiss = { warningsVisible = false },
            onSelect = onSelectRecoveryWarning,
        )
    }
}
