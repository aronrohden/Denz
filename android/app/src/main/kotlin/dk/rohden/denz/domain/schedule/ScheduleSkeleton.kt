package dk.rohden.denz.domain.schedule

import dk.rohden.denz.domain.program.PhaseLength
import java.time.Instant

data class ScheduleSkeleton(
    val programId: String,
    val programName: String,
    val phases: List<SchedulePhase>,
)

data class SchedulePhase(
    val id: String,
    val name: String?,
    val length: PhaseLength,
    val gapDays: Int,
    val days: List<ScheduleDay>,
)

data class ScheduleDay(
    val id: String,
    val createdAt: Instant,
    val rest: Boolean,
    val sessions: List<ScheduleSession>,
)

data class ScheduleSession(
    val id: String,
    val name: String?,
    /** Minutes after local midnight; null means this session has no time of day. */
    val timeOfDayMinutes: Int?,
)

data class ProgramRun(
    val id: String,
    val programId: String,
    val createdAt: Instant,
    val startDay: java.time.LocalDate,
)

data class SlotKey(
    val phaseId: String,
    val iteration: Int,
    val dayId: String,
)

data class GapKey(
    val phaseId: String,
    val iteration: Int,
    val index: Int,
)

data class OccurrenceKey(
    val runId: String,
    val slot: SlotKey,
    val sessionId: String,
)

sealed interface Decision {
    val id: String
    val createdAt: Instant

    data class SkipPhase(
        override val id: String,
        override val createdAt: Instant,
        val phaseId: String,
    ) : Decision

    data class RepeatPhase(
        override val id: String,
        override val createdAt: Instant,
        val phaseId: String,
    ) : Decision

    data class Unknown(
        override val id: String,
        override val createdAt: Instant,
        val kind: String,
    ) : Decision
}

data class Performed(
    val occurrence: OccurrenceKey?,
    val programId: String,
    val logId: String,
    val startedAt: Instant,
    val zoneId: String,
    val state: PerformedState,
    val displayName: String,
    val programName: String,
    val exerciseIds: Set<String> = emptySet(),
)

enum class PerformedState {
    STARTED,
    COMPLETED,
    AUTO_FINISHED,
}

data class SessionPosition(
    val programName: String,
    val phaseId: String,
    val phaseName: String,
    val phaseNumber: Int,
    val phaseCount: Int,
    val iteration: Int,
    val dayNumber: Int,
    val dayCount: Int,
)
