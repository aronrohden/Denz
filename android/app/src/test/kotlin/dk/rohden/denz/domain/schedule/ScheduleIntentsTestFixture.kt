package dk.rohden.denz.domain.schedule

import dk.rohden.denz.domain.program.PhaseLength
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

abstract class ScheduleIntentsTestFixture {
    protected val zone = ZoneId.of("Europe/Copenhagen")
    protected val start = LocalDate.of(2027, 1, 4)

    protected fun apply(
        schedule: ScheduleSkeleton,
        original: Projection,
        intent: ScheduleIntent,
        today: LocalDate,
        id: Int,
        performed: List<Performed> = emptyList(),
    ): Pair<Projection, ScheduleIntentPlan> {
        val plan = requirePlan(original, intent, today, id)
        return project(schedule, today, performed = performed, decisions = plan.decisions) to plan
    }

    protected fun requirePlan(
        projection: Projection,
        intent: ScheduleIntent,
        today: LocalDate,
        id: Int = 1,
    ) = checkNotNull(
        ScheduleIntents.plan(
            projection,
            intent,
            today,
            Instant.EPOCH,
        ) { "decision-$id-${nextId++}" },
    )

    protected var nextId = 0

    protected fun project(
        schedule: ScheduleSkeleton,
        today: LocalDate,
        performed: List<Performed> = emptyList(),
        decisions: List<Decision> = emptyList(),
        startDay: LocalDate = start,
    ) = ScheduleProjector.project(
        schedule,
        run(schedule, startDay),
        today,
        today.plusDays(40),
        zone,
        decisions,
        performed,
    )

    protected fun run(
        schedule: ScheduleSkeleton,
        startDay: LocalDate = start,
    ) = ProgramRun("run-${schedule.programId}", schedule.programId, Instant.EPOCH, startDay)

    protected fun performed(
        run: ProgramRun,
        schedule: ScheduleSkeleton,
        sessionId: String,
        date: LocalDate,
    ): Performed {
        val slot =
            SequenceWalker
                .walk(schedule)
                .filterIsInstance<ScheduleSlot.Day>()
                .first { value -> value.day.sessions.any { it.id == sessionId } }
        return Performed(
            occurrence = OccurrenceKey(run.id, slot.key, sessionId),
            programId = schedule.programId,
            logId = "log-$sessionId",
            startedAt = date.atTime(8, 0).atZone(zone).toInstant(),
            zoneId = zone.id,
            state = PerformedState.COMPLETED,
            displayName = sessionId,
            programName = schedule.programName,
        )
    }

    protected fun generatedSchedule(seed: Int): ScheduleSkeleton {
        val days =
            (0 until 8).map { index ->
                val sessions = (0 until 1 + (seed + index) % 3).map { session -> "Session $seed-$index-$session" }
                training(*sessions.toTypedArray())
            }
        return skeleton(listOf(phase(days = days)), "program-$seed")
    }

    protected fun skeleton(
        phases: List<SchedulePhase>,
        id: String = "strength",
    ) = ScheduleSkeleton(id, id.replaceFirstChar(Char::uppercase), phases)

    protected fun phase(
        id: String = "phase",
        days: List<ScheduleDay>,
        length: PhaseLength = PhaseLength.Once,
        gapDays: Int = 0,
    ) = SchedulePhase(id, id.replaceFirstChar(Char::uppercase), length, gapDays, days)

    protected fun training(vararg sessions: String) =
        ScheduleDay(
            id = sessions.firstOrNull()?.lowercase() ?: "rest",
            createdAt = Instant.EPOCH,
            rest = sessions.isEmpty(),
            sessions = sessions.map { ScheduleSession(it, it, null) },
        )

    protected fun rest() = ScheduleDay("rest-${restDays++}", Instant.EPOCH, true, emptyList())

    private var restDays = 0
}
