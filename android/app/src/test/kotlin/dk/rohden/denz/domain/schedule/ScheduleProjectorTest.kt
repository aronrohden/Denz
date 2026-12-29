package dk.rohden.denz.domain.schedule

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.hasSize
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.domain.program.PhaseLength
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class ScheduleProjectorTest {
    private val zone = ZoneId.of("Europe/Copenhagen")
    private val start = LocalDate.of(2027, 1, 4)

    @Test
    fun datesFollowStartDateAndRestDaysConsumeOneCalendarDay() {
        val projection = project(skeleton(listOf(phase(days = listOf(training("Push"), rest(), training("Pull"))))))

        assertThat(projection.sessions.map { it.name to it.date })
            .containsExactly("Push" to start, "Pull" to start.plusDays(2))
        assertThat(
            projection.entries
                .filterIsInstance<ProjectionEntry.Rest>()
                .single()
                .date,
        ).isEqualTo(start.plusDays(1))
    }

    @Test
    fun repeatedPhasesRunTheirDaysThenGapBeforeTheNextPhase() {
        val first =
            phase(
                id = "base",
                days = listOf(training("A"), rest(), training("B")),
                length = PhaseLength.Repeat(2),
                gap = 2,
            )
        val second = phase(id = "peak", days = listOf(training("Peak")))
        val projection = project(skeleton(listOf(first, second)))

        assertThat(projection.sessions.map { it.date })
            .containsExactly(start, start.plusDays(2), start.plusDays(3), start.plusDays(5), start.plusDays(8))
        assertThat(
            projection.entries.filterIsInstance<ProjectionEntry.Rest>().map { it.date },
        ).containsExactly(start.plusDays(1), start.plusDays(4), start.plusDays(6), start.plusDays(7))
    }

    @Test
    fun foreverPhaseProjectsThroughTheRequestedHorizonAndHasNoEndDate() {
        val skeleton = skeleton(listOf(phase(days = (1..7).map { training("Day $it") }, length = PhaseLength.Forever)))
        val horizon = start.plusDays(365)
        val projection = ScheduleProjector.project(skeleton, run(skeleton), start, horizon, zone)

        assertThat(projection.entries.last().date).isEqualTo(horizon)
        assertThat(projection.sessions.size).isEqualTo(366)
        assertThat(projection.endDate).isNull()
    }

    @Test
    fun skippedPhasesDoNotCountAndUnnamedPhasesUseTheNumberFallback() {
        val base = phase(id = "base", name = "Base", days = listOf(training("A")))
        val unnamed =
            phase(
                id = "unnamed",
                name = null,
                days = listOf(training("B1"), rest(), training("B3")),
            )
        val peak = phase(id = "peak", name = "Peak", days = listOf(training("C")))
        val skeleton = skeleton(listOf(base, unnamed, peak))
        val projection =
            ScheduleProjector.project(
                skeleton,
                run(skeleton),
                start,
                start.plusDays(3),
                zone,
                decisions = listOf(Decision.SkipPhase("skip", Instant.EPOCH, "base")),
            )

        val unnamedPosition = projection.sessions.first { it.sessionId == "B1" }.position
        assertThat(unnamedPosition.phaseName).isEqualTo("Phase 1")
        assertThat(unnamedPosition.phaseNumber to unnamedPosition.phaseCount).isEqualTo(1 to 2)
        assertThat(unnamedPosition.dayNumber to unnamedPosition.dayCount).isEqualTo(1 to 3)
        assertThat(
            projection.sessions
                .first { it.sessionId == "B3" }
                .position
                .dayNumber,
        ).isEqualTo(3)
        assertThat(
            projection.sessions
                .last()
                .position.phaseNumber,
        ).isEqualTo(2)
    }

    @Test
    fun severalProgramsKeepTheirIndependentStartDatesAndSlots() {
        val strength = skeleton(listOf(phase(id = "strength", days = listOf(training("Push"), training("Pull")))))
        val running = skeleton(listOf(phase(id = "running", days = listOf(training("Run"), rest()))), id = "running")
        val strengthProjection = project(strength, start)
        val runningProjection = project(running, start.plusDays(2))

        assertThat(strengthProjection.sessions.map { it.date }).containsExactly(start, start.plusDays(1))
        assertThat(runningProjection.sessions.single().date).isEqualTo(start.plusDays(2))
        assertThat(strengthProjection.sessions.none { it.programId == running.programId }).isEqualTo(true)
    }

    @Test
    fun sessionsOnOneDayKeepPlanOrderAndWallClockMinutes() {
        val day =
            ScheduleDay(
                id = "day",
                createdAt = Instant.EPOCH,
                rest = false,
                sessions =
                    listOf(
                        ScheduleSession("run", "Run", 7 * 60),
                        ScheduleSession("lift", "Lift", 18 * 60 + 30),
                    ),
            )
        val skeleton = skeleton(listOf(phase(days = listOf(day))))
        val projection = project(skeleton)

        assertThat(projection.sessions.map { it.date }).containsExactly(start, start)
        assertThat(projection.sessions.map { it.timeOfDayMinutes }).containsExactly(420, 1_110)
        assertThat(projection.sessions.map { it.name }).containsExactly("Run", "Lift")
    }

    @Test
    fun determinismMonotonicityConservationAndPrefixHoldForSeededSchedules() {
        repeat(500) { seed ->
            ScheduleGen.assertProperties(seed)
        }
    }

    @Test
    fun generatedFailureShrinkingDropsDecisionsPhasesAndDaysWhileFailureRemains() {
        val skeleton =
            skeleton(
                listOf(
                    phase("base", days = listOf(training("A"), training("B"))),
                    phase("peak", days = listOf(training("C"), training("D"))),
                ),
            )
        val original =
            ScheduleGenCase(
                skeleton = skeleton,
                startDay = start,
                decisions =
                    listOf(
                        Decision.SkipPhase("skip", Instant.EPOCH, "base"),
                        Decision.RepeatPhase("repeat", Instant.EPOCH.plusSeconds(1), "peak"),
                    ),
                performed = emptyList(),
            )

        val shrunk = ScheduleGen.shrink(original) { true }

        assertThat(shrunk.skeleton.phases).hasSize(1)
        assertThat(
            shrunk.skeleton.phases
                .single()
                .days,
        ).hasSize(1)
        assertThat(shrunk.decisions).isEqualTo(emptyList())
    }

    private fun project(
        skeleton: ScheduleSkeleton,
        runDate: LocalDate = start,
    ) = ScheduleProjector.project(skeleton, run(skeleton, runDate), start, start.plusDays(30), zone)

    private fun run(
        skeleton: ScheduleSkeleton,
        day: LocalDate = start,
    ) = ProgramRun("run-${skeleton.programId}", skeleton.programId, Instant.EPOCH, day)

    private fun skeleton(
        phases: List<SchedulePhase>,
        id: String = "strength",
    ) = ScheduleSkeleton(id, id.replaceFirstChar(Char::uppercase), phases)

    private fun phase(
        id: String = "phase",
        name: String? = id.replaceFirstChar(Char::uppercase),
        days: List<ScheduleDay>,
        length: PhaseLength = PhaseLength.Once,
        gap: Int = 0,
    ) = SchedulePhase(id, name, length, gap, days)

    private fun training(name: String) =
        ScheduleDay("day-$name", Instant.EPOCH, false, listOf(ScheduleSession(name, name, null)))

    private fun rest() = ScheduleDay("rest", Instant.EPOCH, true, emptyList())
}
