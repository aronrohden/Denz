package dk.rohden.denz.recovery.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DetailAction
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.PillDetail
import dk.rohden.denz.domain.format.formatNumber
import dk.rohden.denz.domain.program.MAX_DAYS_PER_PHASE
import java.time.format.DateTimeFormatter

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
    val hasWithinProgramMoveDay =
        conflicts.any { !it.crossProgram && it.laterPhaseDayCount in 2..MAX_DAYS_PER_PHASE }
    val actions =
        buildList {
            if (!readOnly && hasWithinProgramMoveDay) {
                onMoveDay?.let { add(DetailAction(stringResource(R.string.recovery_move_day), it)) }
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
internal fun recoveryConflictReason(conflict: RecoveryConflictDetail): String =
    if (conflict.crossProgram) {
        crossProgramReason(conflict)
    } else {
        withinProgramReason(conflict)
    }

@Composable
private fun crossProgramReason(conflict: RecoveryConflictDetail): String {
    val regional = LocalRegionalSettings.current
    val locale = regional.locale
    val date = conflict.otherDate
    val program = conflict.otherProgramName
    return if (date == null || program == null) {
        stringResource(R.string.recovery_detail_unavailable)
    } else {
        val session = conflict.otherSessionName ?: stringResource(R.string.recovery_other_session_unknown)
        val day = date.format(DateTimeFormatter.ofPattern("EEEE", locale))
        val formattedElapsed = formatNumber(conflict.elapsedHours.toBigDecimal(), locale, maxFractionDigits = 0)
        val formattedRequired = formatNumber(conflict.requiredHours.toBigDecimal(), locale, maxFractionDigits = 0)
        conflict.otherTime?.let { time ->
            stringResource(
                R.string.recovery_detail_cross_program_timed,
                conflict.muscleName,
                program,
                session,
                day,
                time.format(DateTimeFormatter.ofPattern(regional.timePattern, locale)),
                formattedElapsed,
                formattedRequired,
            )
        } ?: stringResource(
            R.string.recovery_detail_cross_program_date,
            conflict.muscleName,
            program,
            session,
            day,
            formattedElapsed,
            formattedRequired,
        )
    }
}

@Composable
private fun withinProgramReason(conflict: RecoveryConflictDetail): String {
    val locale = LocalRegionalSettings.current.locale
    val formattedElapsed = formatNumber(conflict.elapsedHours.toBigDecimal(), locale, maxFractionDigits = 0)
    val formattedRequired = formatNumber(conflict.requiredHours.toBigDecimal(), locale, maxFractionDigits = 0)
    val day = stringResource(R.string.program_day, conflict.earlierDayNumber)
    val session =
        conflict.earlierSessionName ?: stringResource(R.string.program_session, conflict.earlierSessionNumber)
    val location =
        if (conflict.earlierPhaseCount > 1) {
            val phase = conflict.earlierPhaseName ?: stringResource(R.string.program_phase, conflict.earlierPhaseNumber)
            stringResource(R.string.recovery_location_day_phase_session, day, phase, session)
        } else {
            stringResource(R.string.recovery_location_day_session, day, session)
        }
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
