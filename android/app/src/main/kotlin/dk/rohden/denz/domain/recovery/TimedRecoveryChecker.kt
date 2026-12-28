package dk.rohden.denz.domain.recovery

import java.time.LocalDate
import java.time.LocalTime

data class TimedRecoverySession(
    val programId: String,
    val programName: String,
    val sessionId: String,
    val sessionName: String?,
    val moment: Moment,
    val muscles: MuscleSet,
)

object TimedRecoveryChecker {
    fun check(
        sessions: List<TimedRecoverySession>,
        inputs: RecoveryInputs,
        laterProgramId: String? = null,
    ): RecoveryReport {
        if (inputs.mode == RecoveryMode.OFF || !inputs.crossProgramRecovery || sessions.size < 2) {
            return RecoveryReport()
        }

        val ordered =
            sessions.sortedWith(
                compareBy<TimedRecoverySession> { it.moment }
                    .thenBy { it.programId }
                    .thenBy { it.sessionId },
            )
        val conflicts = mutableListOf<RecoveryConflict>()
        ordered.forEachIndexed { laterIndex, later ->
            if (laterProgramId != null && later.programId != laterProgramId) return@forEachIndexed
            later.muscles.indexes().forEach { muscleIndex ->
                val muscle = inputs.muscleAt(muscleIndex)
                val earlier =
                    ordered.subList(0, laterIndex).lastOrNull { previous ->
                        previous.programId != later.programId && previous.muscles.contains(muscleIndex)
                    } ?: return@forEach
                val elapsed =
                    later.moment
                        .elapsedSince(earlier.moment)
                        .toMinutes()
                        .toInt()
                val required = muscle.recoveryHours * MINUTES_PER_HOUR
                if (elapsed < required) {
                    conflicts +=
                        RecoveryConflict(
                            key =
                                ConflictKey(
                                    muscleId = muscle.id,
                                    earlierSessionId = earlier.sessionId,
                                    laterSessionId = later.sessionId,
                                    kind = ConflictKind.CROSS_PROGRAM,
                                    otherProgramId = earlier.programId,
                                ),
                            muscleId = muscle.id,
                            earlierSessionId = earlier.sessionId,
                            laterSessionId = later.sessionId,
                            elapsedMinutes = elapsed,
                            requiredMinutes = required,
                            otherProgramName = earlier.programName,
                            otherSessionName = earlier.sessionName,
                            otherDate = earlier.moment.date,
                            otherTime = earlier.moment.dateTime?.toLocalTime(),
                        )
                }
            }
        }
        return RecoveryReport(conflicts)
    }
}

private const val MINUTES_PER_HOUR = 60
