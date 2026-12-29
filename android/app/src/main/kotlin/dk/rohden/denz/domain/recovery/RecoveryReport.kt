package dk.rohden.denz.domain.recovery

import java.time.LocalDate
import java.time.LocalTime

enum class ConflictKind {
    IN_PHASE,
    WRAP_AROUND,
    TRANSITION,
    CROSS_PROGRAM,
}

data class ConflictKey(
    val muscleId: String,
    val earlierSessionId: String,
    val laterSessionId: String,
    val kind: ConflictKind,
    val otherProgramId: String? = null,
)

data class RecoveryConflict(
    val key: ConflictKey,
    val muscleId: String,
    val earlierSessionId: String,
    val laterSessionId: String,
    val elapsedMinutes: Int,
    val requiredMinutes: Int,
    val otherProgramName: String? = null,
    val otherSessionName: String? = null,
    val otherDate: LocalDate? = null,
    val otherTime: LocalTime? = null,
)

data class RecoveryReport(
    val conflicts: List<RecoveryConflict> = emptyList(),
) {
    val conflictsByLaterSession: Map<String, List<RecoveryConflict>> by lazy(LazyThreadSafetyMode.NONE) {
        conflicts.groupBy { it.laterSessionId }
    }

    val conflictingSessionIds: Set<String> get() = conflictsByLaterSession.keys

    val warningCount: Int get() = conflictingSessionIds.size
}
