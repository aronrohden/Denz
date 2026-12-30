package dk.rohden.denz.recovery.ui

import dk.rohden.denz.domain.exercise.NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.cutForDisplay
import dk.rohden.denz.domain.program.PLAN_NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.program.PROGRAM_NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.recovery.RecoveryInputs
import dk.rohden.denz.domain.recovery.RecoveryWarning
import dk.rohden.denz.domain.recovery.RecoveryWarningDirection
import dk.rohden.denz.domain.schedule.ProjectionEntry

object ExecutionRecoveryPillMapper {
    fun map(
        candidate: ProjectionEntry.Session,
        warnings: List<RecoveryWarning>,
        inputs: RecoveryInputs,
    ): RecoveryPillModel? {
        val conflicts =
            warnings.mapNotNull { warning ->
                val muscle = inputs.muscles.firstOrNull { it.id == warning.muscleId } ?: return@mapNotNull null
                val other = warning.otherRef
                val otherIsEarlier = warning.direction == RecoveryWarningDirection.BEFORE
                RecoveryConflictDetail(
                    muscleId = muscle.id,
                    muscleName = muscle.name.cutForDisplay(NAME_MAX_CODE_POINTS),
                    earlierSessionId = if (otherIsEarlier) other.id else candidate.sessionId,
                    earlierSessionName = if (otherIsEarlier) other.sessionName else candidate.name,
                    earlierSessionNumber = if (otherIsEarlier) 1 else candidate.sessionNumber,
                    earlierDayNumber = candidate.position.dayNumber,
                    earlierPhaseName = candidate.position.phaseName,
                    earlierPhaseNumber = candidate.position.phaseNumber,
                    earlierPhaseCount = candidate.position.phaseCount,
                    laterSessionId = if (otherIsEarlier) candidate.sessionId else other.id,
                    laterSessionName = if (otherIsEarlier) candidate.name else other.sessionName,
                    laterSessionNumber = if (otherIsEarlier) candidate.sessionNumber else 1,
                    laterDayId = candidate.occurrence.slot.dayId,
                    laterDayNumber = candidate.position.dayNumber,
                    laterPhaseId = candidate.position.phaseId,
                    laterPhaseName = candidate.position.phaseName,
                    laterPhaseNumber = candidate.position.phaseNumber,
                    laterPhaseDayCount = candidate.position.dayCount,
                    elapsedHours = warning.elapsed.toHours().toInt(),
                    requiredHours = warning.required.toHours().toInt(),
                    previousRepetition = false,
                    previousPhase = false,
                    crossProgram = true,
                    otherProgramName = other.programName?.cutForDisplay(PROGRAM_NAME_MAX_CODE_POINTS),
                    otherSessionName = other.sessionName?.cutForDisplay(PLAN_NAME_MAX_CODE_POINTS),
                    otherDate = other.moment.date,
                    otherTime = other.moment.dateTime?.toLocalTime(),
                    direction = warning.direction,
                )
            }
        val worst = conflicts.firstOrNull() ?: return null
        return RecoveryPillModel(
            muscleName = worst.muscleName,
            elapsedHours = worst.elapsedHours,
            requiredHours = worst.requiredHours,
            furtherGroups = conflicts.map { it.muscleId }.distinct().size - 1,
            conflicts = conflicts,
        )
    }
}
