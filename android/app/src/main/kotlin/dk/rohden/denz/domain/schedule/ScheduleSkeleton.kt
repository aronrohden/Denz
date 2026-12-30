package dk.rohden.denz.domain.schedule

import dk.rohden.denz.domain.program.PhaseLength
import java.time.Instant
import java.time.LocalDate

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
    val decidedDay: LocalDate

    data class MoveDay(
        override val id: String,
        override val createdAt: Instant,
        val slot: SlotKey,
        val targetDay: LocalDate,
        override val decidedDay: LocalDate,
    ) : Decision

    data class MoveSession(
        override val id: String,
        override val createdAt: Instant,
        val occurrence: OccurrenceKey,
        val targetDay: LocalDate,
        override val decidedDay: LocalDate,
    ) : Decision

    data class SkipSession(
        override val id: String,
        override val createdAt: Instant,
        val occurrence: OccurrenceKey,
        override val decidedDay: LocalDate,
        /** The date the occurrence showed when it was skipped; null in rows written before it was stored. */
        val targetDay: LocalDate? = null,
    ) : Decision

    data class EndPhase(
        override val id: String,
        override val createdAt: Instant,
        val firstDroppedSlot: SlotKey,
        override val decidedDay: LocalDate,
    ) : Decision

    data class SkipPhase(
        override val id: String,
        override val createdAt: Instant,
        val phaseId: String,
        override val decidedDay: LocalDate,
    ) : Decision

    data class RepeatPhase(
        override val id: String,
        override val createdAt: Instant,
        val phaseId: String,
        override val decidedDay: LocalDate,
    ) : Decision

    data class StartAhead(
        override val id: String,
        override val createdAt: Instant,
        val targetSlot: SlotKey,
        val beforeSlot: SlotKey,
        val targetDay: LocalDate,
        override val decidedDay: LocalDate,
    ) : Decision

    data class Unknown(
        override val id: String,
        override val createdAt: Instant,
        val kind: String,
        override val decidedDay: LocalDate,
    ) : Decision
}

/** The order in which decisions were made, the same on every device. */
internal val decisionOrder = compareBy<Decision>(Decision::createdAt, Decision::id)

enum class ScheduleScope {
    SESSION,
    DAY,
}

sealed interface ScheduleIntent {
    data class Push(
        val occurrence: OccurrenceKey,
        val scope: ScheduleScope,
    ) : ScheduleIntent

    data class Skip(
        val occurrence: OccurrenceKey,
        val scope: ScheduleScope,
    ) : ScheduleIntent

    data object SkipPendingMissed : ScheduleIntent

    data object PickUpTheSlack : ScheduleIntent

    data class StartAhead(
        val occurrence: OccurrenceKey,
        val choice: StartAheadChoice,
    ) : ScheduleIntent

    data class EndPhase(
        val phaseId: String,
    ) : ScheduleIntent

    data class SkipPhase(
        val phaseId: String,
    ) : ScheduleIntent

    data class RepeatPhase(
        val phaseId: String,
    ) : ScheduleIntent
}

enum class StartAheadChoice {
    MOVE_SKIPPED_OVER,
    SKIP_SKIPPED_OVER,
}

data class ScheduleInverse(
    val decisionIds: Set<String>,
    val restoreActiveProgram: Boolean = false,
    val runId: String? = null,
)

data class ScheduleIntentPlan(
    val decisions: List<Decision>,
    val inverse: ScheduleInverse,
    val completesRun: Boolean = false,
)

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
    /** Null when unnamed, which the UI shows as "Phase N" from [phaseNumber]. */
    val phaseName: String?,
    val phaseNumber: Int,
    val phaseCount: Int,
    val iteration: Int,
    val dayNumber: Int,
    val dayCount: Int,
)
