package dk.rohden.denz.data.schedule

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.schedule.Decision
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.ProgramRun
import dk.rohden.denz.domain.schedule.ScheduleDay
import dk.rohden.denz.domain.schedule.SchedulePhase
import dk.rohden.denz.domain.schedule.ScheduleProjector
import dk.rohden.denz.domain.schedule.ScheduleSession
import dk.rohden.denz.domain.schedule.ScheduleSkeleton
import dk.rohden.denz.domain.schedule.SlotKey
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class ScheduleDecisionEntityTest {
    private val day = LocalDate.of(2027, 1, 4)
    private val slot = SlotKey("phase", 2, "day")
    private val occurrence = OccurrenceKey("run", slot, "session")

    @Test
    fun everyDesignDecisionKindRoundTripsThroughTheSyncReadyEntity() {
        val decisions =
            listOf(
                Decision.MoveDay("move-day", Instant.EPOCH, slot, day.plusDays(3), day),
                Decision.MoveSession("move-session", Instant.EPOCH, occurrence, day.plusDays(2), day),
                Decision.SkipSession("skip-session", Instant.EPOCH, occurrence, day),
                Decision.EndPhase("end-phase", Instant.EPOCH, slot, day),
                Decision.SkipPhase("skip-phase", Instant.EPOCH, "phase", day),
                Decision.RepeatPhase("repeat-phase", Instant.EPOCH, "phase", day),
                Decision.StartAhead(
                    "start-ahead",
                    Instant.EPOCH,
                    slot,
                    slot.copy(dayId = "before"),
                    day.plusDays(1),
                    day,
                ),
            )

        assertThat(decisions.map { it.toEntity("program", "run").kind })
            .containsExactly(
                "move_day",
                "move_session",
                "skip_session",
                "end_phase",
                "skip_phase",
                "repeat_phase",
                "start_ahead",
            )
        decisions.forEach { decision ->
            assertThat(decision.toEntity("program", "run").toDecisionOrNull()).isEqualTo(decision)
        }
    }

    @Test
    fun aSkipKeepsTheDateItWasShownOnAndAnOutOfRangeOneMakesTheRowInert() {
        val stored =
            Decision.SkipSession("skip", Instant.EPOCH, occurrence, day, day.plusDays(1)).toEntity("program", "run")

        assertThat(stored.targetDay).isEqualTo(day.plusDays(1).toEpochDay())
        assertThat(stored.toDecisionOrNull())
            .isEqualTo(Decision.SkipSession("skip", Instant.EPOCH, occurrence, day, day.plusDays(1)))
        assertThat(stored.copy(targetDay = null).toDecisionOrNull())
            .isEqualTo(Decision.SkipSession("skip", Instant.EPOCH, occurrence, day))
        assertThat(stored.copy(targetDay = 2_932_897).toDecisionOrNull())
            .isEqualTo(Decision.Unknown("skip", Instant.EPOCH, "skip_session", day))
    }

    @Test
    fun unknownKindsAreKeptAsInertDecisionsAndOutOfRangeDatesAreIgnored() {
        val stored =
            Decision
                .MoveDay("decision", Instant.EPOCH, slot, day.plusDays(1), day)
                .toEntity("program", "run")
                .copy(kind = "future_kind")

        assertThat(stored.toDecisionOrNull()).isEqualTo(Decision.Unknown("decision", Instant.EPOCH, "future_kind", day))
        assertThat(stored.copy(decidedDay = 2_932_897).toDecisionOrNull()).isEqualTo(null)
    }

    @Test
    fun generatedMalformedRowsAreInertAndOutOfRangeIterationsAreIgnored() {
        val today = LocalDate.of(2027, 1, 4)
        val base =
            Decision
                .MoveDay("base", Instant.EPOCH, slot.copy(iteration = 0), today.plusDays(1), today)
                .toEntity("program", "run")
        val rows = malformedRows(base, today)
        val skeleton = foreverSkeleton()
        val run = ProgramRun("run", "program", Instant.EPOCH, today)
        val baseline = ScheduleProjector.project(skeleton, run, today, today.plusDays(10), ZoneOffset.UTC)
        val decoded = rows.mapNotNull { it.toDecisionOrNull() }
        val result =
            ScheduleProjector.project(
                skeleton,
                run,
                today,
                today.plusDays(10),
                ZoneOffset.UTC,
                decisions = decoded,
            )

        assertThat(result).isEqualTo(baseline)
        assertThat(result.isComplete).isEqualTo(false)
        assertThat(result.currentPhaseId).isEqualTo("phase")
        assertThat(result.phases.single().firstUnresolvedSlot).isEqualTo(SlotKey("phase", 0, "day"))
        assertThat(rows.single { it.id == "unknown-kind" }.kind).isEqualTo("newer_kind")
        assertThat(rows.single { it.id == "unknown-kind" }.toDecisionOrNull())
            .isEqualTo(Decision.Unknown("unknown-kind", Instant.EPOCH, "newer_kind", today))
        assertThat(rows.first { it.id == "bad-decided-1" }.toDecisionOrNull()).isNull()
    }

    @Test
    fun anEndRowWhoseDayWasDeletedStillEndsItsPhase() {
        val today = LocalDate.of(2027, 1, 4)
        val stored =
            Decision
                .EndPhase("end", Instant.EPOCH, SlotKey("phase", 0, "deleted-day"), today)
                .toEntity("program", "run")
        val run = ProgramRun("run", "program", Instant.EPOCH, today)

        val projection =
            ScheduleProjector.project(
                foreverSkeleton(),
                run,
                today,
                today.plusDays(10),
                ZoneOffset.UTC,
                decisions = listOfNotNull(stored.toDecisionOrNull()),
            )

        assertThat(projection.sessions.map { it.date }).containsExactly()
        assertThat(projection.phases.single().ended).isEqualTo(true)
        assertThat(projection.isComplete).isEqualTo(true)
    }

    private fun malformedRows(
        base: ScheduleDecisionEntity,
        today: LocalDate,
    ): List<ScheduleDecisionEntity> =
        buildList {
            listOf(Long.MIN_VALUE, -1L, 2_932_897L, Long.MAX_VALUE).forEachIndexed { index, epochDay ->
                add(base.copy(id = "bad-decided-$index", decidedDay = epochDay))
                add(base.copy(id = "bad-target-$index", targetDay = epochDay))
            }
            listOf(Int.MIN_VALUE, -1, 10_000, 10_001, Int.MAX_VALUE).forEach { iteration ->
                add(base.copy(id = "bad-move-day-$iteration", iteration = iteration))
                add(base.copy(id = "bad-move-session-$iteration", kind = "move_session", iteration = iteration))
                add(base.copy(id = "bad-skip-session-$iteration", kind = "skip_session", iteration = iteration))
                add(base.copy(id = "bad-end-phase-$iteration", kind = "end_phase", iteration = iteration))
                add(
                    base.copy(
                        id = "bad-start-ahead-$iteration",
                        kind = "start_ahead",
                        beforePhaseId = "phase",
                        beforeIteration = iteration,
                        beforeDayId = "day",
                    ),
                )
            }
            add(base.copy(id = "missing-move-day", dayId = null))
            add(base.copy(id = "missing-move-target", targetDay = null))
            add(base.copy(id = "missing-session", kind = "skip_session", sessionId = null))
            add(base.copy(id = "missing-phase", kind = "skip_phase", phaseId = null))
            add(base.copy(id = "missing-repeat-phase", kind = "repeat_phase", phaseId = null))
            add(base.copy(id = "missing-ahead-target", kind = "start_ahead", beforeDayId = null))
            add(base.copy(id = "unknown-kind", kind = "newer_kind"))
            add(base.copy(id = "dangling-move-day", dayId = "deleted-day"))
            add(base.copy(id = "dangling-skip-phase", kind = "skip_phase", phaseId = "deleted-phase"))
            add(base.copy(id = "dangling-repeat-phase", kind = "repeat_phase", phaseId = "deleted-phase"))
            add(base.copy(id = "dangling-session", kind = "skip_session", sessionId = "deleted-session"))
            add(base.copy(id = "dangling-end", kind = "end_phase", phaseId = "deleted-phase"))
            add(
                base.copy(
                    id = "self-ahead",
                    kind = "start_ahead",
                    beforePhaseId = "phase",
                    beforeIteration = 0,
                    beforeDayId = "day",
                    targetDay = today.toEpochDay(),
                ),
            )
            add(base.copy(id = "too-far-ahead", targetDay = today.plusYears(11).toEpochDay()))
        }

    private fun foreverSkeleton() =
        ScheduleSkeleton(
            "program",
            "Program",
            listOf(
                SchedulePhase(
                    "phase",
                    "Base",
                    PhaseLength.Forever,
                    0,
                    listOf(
                        ScheduleDay("day", Instant.EPOCH, false, listOf(ScheduleSession("session", "Push", null))),
                    ),
                ),
            ),
        )

    @Test
    fun thousandsOfRepeatRowsCannotExpandIterationsPastTheBoundOrTheHorizon() {
        val today = LocalDate.of(2027, 1, 4)
        val repeat = Decision.RepeatPhase("repeat", Instant.EPOCH, "phase", today).toEntity("program", "run")
        val decisions =
            (0 until 12_000).map { index ->
                repeat
                    .copy(id = "repeat-$index", createdAt = Instant.ofEpochSecond(index.toLong()))
                    .toDecisionOrNull()!!
            }
        val skeleton =
            ScheduleSkeleton(
                "program",
                "Program",
                listOf(
                    SchedulePhase(
                        "phase",
                        "Base",
                        PhaseLength.Once,
                        0,
                        listOf(
                            ScheduleDay("day", Instant.EPOCH, false, listOf(ScheduleSession("session", "Push", null))),
                        ),
                    ),
                ),
            )
        val projection =
            ScheduleProjector.project(
                skeleton,
                ProgramRun("run", "program", Instant.EPOCH, today),
                today,
                today.plusDays(1),
                ZoneOffset.UTC,
                decisions = decisions,
            )

        assertThat(projection.sessions.map { it.date }).containsExactly(today, today.plusDays(1))
        assertThat(projection.phases.single().unresolvedSessionCount).isEqualTo(10_000L)
    }
}
