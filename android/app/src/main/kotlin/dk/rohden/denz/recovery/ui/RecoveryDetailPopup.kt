package dk.rohden.denz.recovery.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DetailAction
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.PillDetail
import dk.rohden.denz.domain.format.formatNumber

internal data class RecoveryDetailPopup(
    val detail: PillDetail,
    val forceSheet: Boolean,
)

@Composable
internal fun recoveryDetailContent(
    model: RecoveryPillModel,
    readOnly: Boolean,
    onMoveDay: (() -> Unit)?,
    onSwapExercise: (() -> Unit)?,
    onChangeRecovery: ((String) -> Unit)?,
): RecoveryDetailPopup {
    val conflicts = model.conflicts
    val actions =
        buildList {
            if (!readOnly && onMoveDay != null && conflicts.any { it.laterPhaseDayCount > 1 }) {
                add(DetailAction(stringResource(R.string.recovery_move_day), onMoveDay))
            }
            if (!readOnly && onSwapExercise != null) {
                add(DetailAction(stringResource(R.string.program_swap_exercise), onSwapExercise))
            }
            conflicts.distinctBy { it.muscleId }.forEach { conflict ->
                onChangeRecovery?.let { changeRecovery ->
                    val label =
                        if (conflicts.distinctBy { it.muscleId }.size == 1) {
                            stringResource(R.string.recovery_change)
                        } else {
                            stringResource(R.string.recovery_change_group, conflict.muscleName)
                        }
                    add(DetailAction(label) { changeRecovery(conflict.muscleId) })
                }
            }
        }
    val reasons = conflicts.map { conflict -> recoveryConflictReason(conflict) }
    val reason = reasons.ifEmpty { listOf(stringResource(R.string.recovery_detail_unavailable)) }.joinToString("\n\n")
    return RecoveryDetailPopup(
        detail = PillDetail(stringResource(R.string.recovery_warning_label), reason, actions),
        forceSheet = conflicts.size > 1,
    )
}

@Composable
internal fun recoveryConflictReason(conflict: RecoveryConflictDetail): String {
    val day = stringResource(R.string.program_day, conflict.earlierDayNumber)
    val phase = conflict.earlierPhaseName ?: stringResource(R.string.program_phase, conflict.earlierPhaseNumber)
    val session =
        conflict.earlierSessionName ?: stringResource(R.string.program_session, conflict.earlierSessionNumber)
    val location =
        if (phase == session) {
            stringResource(R.string.recovery_location_day_phase, day, phase)
        } else {
            stringResource(R.string.recovery_location_day_phase_session, day, phase, session)
        }
    val elapsed = conflict.elapsedHours
    val required = conflict.requiredHours
    val locale = LocalRegionalSettings.current.locale
    val formattedElapsed = formatNumber(elapsed.toBigDecimal(), locale, maxFractionDigits = 0)
    val formattedRequired = formatNumber(required.toBigDecimal(), locale, maxFractionDigits = 0)
    return when {
        conflict.previousRepetition -> {
            stringResource(
                R.string.recovery_detail_previous_repetition,
                conflict.muscleName,
                location,
                formattedElapsed,
                formattedRequired,
            )
        }

        conflict.previousPhase -> {
            stringResource(
                R.string.recovery_detail_previous_phase,
                conflict.muscleName,
                location,
                formattedElapsed,
                formattedRequired,
            )
        }

        else -> {
            stringResource(
                R.string.recovery_detail_reason,
                conflict.muscleName,
                location,
                formattedElapsed,
                formattedRequired,
            )
        }
    }
}
