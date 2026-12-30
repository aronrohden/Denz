package dk.rohden.denz.domain.schedule

import dk.rohden.denz.domain.program.MAX_DAYS_PER_PHASE
import dk.rohden.denz.domain.program.MAX_PHASES
import dk.rohden.denz.domain.program.MAX_SESSIONS_PER_DAY
import dk.rohden.denz.domain.program.PhaseLength
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal data class SchedulePerformanceFixture(
    val skeleton: ScheduleSkeleton,
    val run: ProgramRun,
    val decisions: List<Decision>,
    val performed: List<Performed>,
) {
    fun project(): Projection =
        ScheduleProjector.project(
            skeleton = skeleton,
            run = run,
            today = PERFORMANCE_TODAY,
            horizon = PERFORMANCE_TODAY.plusYears(1),
            zone = PERFORMANCE_ZONE,
            decisions = decisions,
            performed = performed,
        )
}

internal const val PERFORMANCE_DECISION_COUNT = 500
internal const val PERFORMANCE_PERFORMED_COUNT = 300

internal val PERFORMANCE_TODAY: LocalDate = LocalDate.of(2027, 1, 4)
internal val PERFORMANCE_ZONE: ZoneId = ZoneId.of("Europe/Copenhagen")

internal fun worstCaseScheduleFixture(programNumber: Int): SchedulePerformanceFixture {
    val programId = "program-$programNumber"
    val programName = "Program $programNumber"
    val phases = worstCasePhases(programId)
    val skeleton = ScheduleSkeleton(programId, programName, phases)
    val run = ProgramRun("run-$programId", programId, Instant.EPOCH, PERFORMANCE_TODAY)
    val occurrences = plannedOccurrences(phases, run)
    val decisions = occurrences.take(PERFORMANCE_DECISION_COUNT).mapIndexed(::moveDecision).toList()
    val performed =
        occurrences
            .take(PERFORMANCE_PERFORMED_COUNT)
            .mapIndexed { index, planned -> planned.toPerformed(index, programId, programName) }
            .toList()
    return SchedulePerformanceFixture(skeleton, run, decisions, performed)
}

private fun worstCasePhases(programId: String): List<SchedulePhase> =
    List(MAX_PHASES) { phaseIndex ->
        val phaseId = "$programId-phase-$phaseIndex"
        SchedulePhase(
            id = phaseId,
            name = phaseId,
            length = PhaseLength.Repeat(REPEAT_ITERATIONS),
            gapDays = 0,
            days = List(MAX_DAYS_PER_PHASE) { dayIndex -> worstCaseDay(phaseId, dayIndex) },
        )
    }

private fun worstCaseDay(
    phaseId: String,
    dayIndex: Int,
): ScheduleDay {
    val dayId = "$phaseId-day-$dayIndex"
    val sessions =
        List(MAX_SESSIONS_PER_DAY) { sessionIndex ->
            val sessionId = "$dayId-session-$sessionIndex"
            ScheduleSession(sessionId, sessionId, sessionIndex * 240)
        }
    return ScheduleDay(dayId, Instant.EPOCH, rest = false, sessions)
}

private fun plannedOccurrences(
    phases: List<SchedulePhase>,
    run: ProgramRun,
): Sequence<PlannedOccurrence> =
    sequence {
        var dayOffset = 0L
        for (phase in phases) {
            for (iteration in 0 until REPEAT_ITERATIONS) {
                for (day in phase.days) {
                    val date = PERFORMANCE_TODAY.plusDays(dayOffset)
                    for (session in day.sessions) {
                        yield(
                            PlannedOccurrence(
                                OccurrenceKey(run.id, SlotKey(phase.id, iteration, day.id), session.id),
                                session.name.orEmpty(),
                                date,
                            ),
                        )
                    }
                    dayOffset++
                }
            }
        }
    }

private fun moveDecision(
    index: Int,
    planned: PlannedOccurrence,
) = Decision.MoveSession(
    id = "move-$index",
    createdAt = Instant.EPOCH.plusSeconds(index.toLong()),
    occurrence = planned.occurrence,
    targetDay = planned.date,
    decidedDay = PERFORMANCE_TODAY,
)

private fun PlannedOccurrence.toPerformed(
    index: Int,
    programId: String,
    programName: String,
) = Performed(
    occurrence = occurrence,
    programId = programId,
    logId = "log-$programId-$index",
    startedAt = date.atStartOfDay(PERFORMANCE_ZONE).toInstant(),
    zoneId = PERFORMANCE_ZONE.id,
    state = PerformedState.COMPLETED,
    displayName = sessionName,
    programName = programName,
)

private data class PlannedOccurrence(
    val occurrence: OccurrenceKey,
    val sessionName: String,
    val date: LocalDate,
)

private const val REPEAT_ITERATIONS = 99
