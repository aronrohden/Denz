package dk.rohden.denz.domain.schedule

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.domain.program.PhaseLength
import org.junit.Test
import java.time.Instant

class SchedulePhaseIntentsTest : ScheduleIntentsTestFixture() {
    @Test
    fun endingTheCurrentRepeatDropsItsRemainingIterationsAndStartsTheNextPhaseToday() {
        val schedule =
            skeleton(
                listOf(
                    phase("base", listOf(training("Base 1"), training("Base 2")), PhaseLength.Repeat(4)),
                    phase("peak", listOf(training("Peak"))),
                ),
            )
        val run = run(schedule)
        val performed =
            listOf(
                performed(run, schedule, "Base 1", start),
                performed(run, schedule, "Base 2", start.plusDays(1)),
            )
        val today = start.plusDays(2)
        val original = project(schedule, today, performed = performed)
        val availability = ScheduleIntents.phaseActions(original, "base")
        val plan = requirePlan(original, ScheduleIntent.EndPhase("base"), today)

        val ended = project(schedule, today, performed = performed, decisions = plan.decisions)

        assertThat(availability.canEnd).isEqualTo(true)
        assertThat(availability.canSkip).isEqualTo(false)
        assertThat(plan.decisions.single()).isEqualTo(
            Decision.EndPhase("decision-1-0", Instant.EPOCH, SlotKey("base", 1, "Base 1".lowercase()), today),
        )
        assertThat(ended.sessions.map { it.name to it.date })
            .containsExactly("Base 1" to start, "Base 2" to start.plusDays(1), "Peak" to today)
    }

    @Test
    fun endingAPhaseKeepsItsGapAndMovesTheNextPhaseAfterIt() {
        val schedule =
            skeleton(
                listOf(
                    phase("base", listOf(training("Base"), training("Later")), gapDays = 7),
                    phase("peak", listOf(training("Peak"))),
                ),
            )
        val original = project(schedule, start)
        val plan = requirePlan(original, ScheduleIntent.EndPhase("base"), start)

        val ended = project(schedule, start, decisions = plan.decisions)

        assertThat(ended.entries.filterIsInstance<ProjectionEntry.Rest>().map { it.date })
            .containsExactly(*(0L..6L).map(start::plusDays).toTypedArray())
        assertThat(ended.sessions.single().date).isEqualTo(start.plusDays(7))
    }

    @Test
    fun endingAPhaseDropsItsPendingMissedSessionWithoutMarkingItSkipped() {
        val schedule =
            skeleton(
                listOf(
                    phase("base", listOf(training("First"), training("Missed"), training("Later"))),
                    phase("peak", listOf(training("Peak"))),
                ),
            )
        val run = run(schedule)
        val performed = performed(run, schedule, "First", start)
        val today = start.plusDays(2)
        val original = project(schedule, today, performed = listOf(performed))
        assertThat(original.pendingMissed.map { it.name }).containsExactly("Missed")
        val plan = requirePlan(original, ScheduleIntent.EndPhase("base"), today)

        val ended = project(schedule, today, performed = listOf(performed), decisions = plan.decisions)

        assertThat(ended.sessions.map { it.name to it.status })
            .containsExactly("First" to SessionStatus.DONE, "Peak" to SessionStatus.TODAY)
        assertThat(ended.pendingMissed).isEqualTo(emptyList())
        assertThat(ended.sessions.any { it.status == SessionStatus.SKIPPED }).isEqualTo(false)
    }

    @Test
    fun skippingABeforeUnstartedFuturePhaseKeepsItsStartDateForTheFollowingPhase() {
        val schedule =
            skeleton(
                listOf(
                    phase("base", listOf(training("Base"))),
                    phase("build", listOf(training("Build 1"), training("Build 2"))),
                    phase("peak", listOf(training("Peak"))),
                ),
            )
        val original = project(schedule, start)
        val availability = ScheduleIntents.phaseActions(original, "build")
        val plan = requirePlan(original, ScheduleIntent.SkipPhase("build"), start)

        val skipped = project(schedule, start, decisions = plan.decisions)

        assertThat(availability.canSkip).isEqualTo(true)
        assertThat(skipped.sessions.map { it.name to it.date })
            .containsExactly("Base" to start, "Peak" to start.plusDays(1))
    }

    @Test
    fun skippingTheFirstPhaseStartsTheLaterPhaseTodayAndMakesItCurrent() {
        val schedule =
            skeleton(
                listOf(
                    phase("base", listOf(training("Base"))),
                    phase("peak", listOf(training("Peak"))),
                ),
            )
        val original = project(schedule, start)
        val plan = requirePlan(original, ScheduleIntent.SkipPhase("base"), start)

        val skipped = project(schedule, start, decisions = plan.decisions)

        assertThat(skipped.sessions.single().name to skipped.sessions.single().date).isEqualTo("Peak" to start)
        assertThat(skipped.currentPhaseId).isEqualTo("peak")
    }

    @Test
    fun theSecondPhaseBecomesCurrentAfterEveryFirstPhaseSessionIsPerformed() {
        val schedule =
            skeleton(
                listOf(
                    phase("base", listOf(training("Base 1"), training("Base 2"))),
                    phase("peak", listOf(training("Peak"))),
                ),
            )
        val run = run(schedule)
        val performed =
            listOf(
                performed(run, schedule, "Base 1", start),
                performed(run, schedule, "Base 2", start.plusDays(1)),
            )

        val reachedSecondPhase = project(schedule, start.plusDays(2), performed = performed)

        assertThat(reachedSecondPhase.sessions.map { it.status })
            .containsExactly(SessionStatus.DONE, SessionStatus.DONE, SessionStatus.TODAY)
        assertThat(reachedSecondPhase.nextPlannedSession?.position?.phaseId).isEqualTo("peak")
        assertThat(reachedSecondPhase.currentPhaseId).isEqualTo("peak")
    }

    @Test
    fun repeatingAFinitePhaseAddsOneIterationBeforeItsGapAndDoesNotChangeThePlanLength() {
        val schedule =
            skeleton(
                listOf(
                    phase("base", listOf(training("Base")), PhaseLength.Repeat(2), gapDays = 2),
                    phase("peak", listOf(training("Peak"))),
                ),
            )
        val original = project(schedule, start)
        val availability = ScheduleIntents.phaseActions(original, "base")
        val laterAvailability = ScheduleIntents.phaseActions(original, "peak")
        val plan = requirePlan(original, ScheduleIntent.RepeatPhase("base"), start)

        val repeated = project(schedule, start, decisions = plan.decisions)

        assertThat(availability.canRepeat).isEqualTo(true)
        assertThat(laterAvailability.canRepeat).isEqualTo(true)
        assertThat(repeated.sessions.map { it.name to it.date })
            .containsExactly(
                "Base" to start,
                "Base" to start.plusDays(1),
                "Base" to start.plusDays(2),
                "Peak" to start.plusDays(5),
            )
        assertThat(schedule.phases.first().length).isEqualTo(PhaseLength.Repeat(2))
    }

    @Test
    fun repeatIsUnavailableForForeverPhases() {
        val schedule = skeleton(listOf(phase("running", listOf(training("Run")), PhaseLength.Forever)))
        val projection = project(schedule, start)

        assertThat(ScheduleIntents.phaseActions(projection, "running").canRepeat).isEqualTo(false)
        assertThat(
            ScheduleIntents.plan(projection, ScheduleIntent.RepeatPhase("running"), start, Instant.EPOCH) { "repeat" },
        ).isNull()
    }

    @Test
    fun thePhaseThatFollowsATodaysGapRemainsCurrent() {
        val schedule =
            skeleton(
                listOf(
                    phase("base", listOf(training("Base")), gapDays = 2),
                    phase("peak", listOf(training("Peak"))),
                ),
            )
        val run = run(schedule)
        val performed = performed(run, schedule, "Base", start)

        val duringGap = project(schedule, start.plusDays(1), performed = listOf(performed))

        assertThat(duringGap.currentPhaseId).isEqualTo("base")
    }

    @Test
    fun finiteProgramCompletionTracksEveryPerformedOccurrence() {
        val schedule =
            skeleton(
                listOf(
                    phase("base", listOf(training("First"), training("Second"), training("Third"))),
                ),
            )
        val run = run(schedule)
        val sessions = listOf("First", "Second", "Third")
        val today = start.plusDays(10)

        sessions.indices.forEach { performedCount ->
            val performed =
                sessions.take(performedCount).mapIndexed { index, session ->
                    performed(run, schedule, session, start.plusDays(index.toLong()))
                }
            val projection = project(schedule, today, performed = performed)

            assertThat(
                projection.phases.single().unresolvedSessionCount,
            ).isEqualTo((sessions.size - performedCount).toLong())
            assertThat(projection.isComplete).isEqualTo(performedCount == sessions.size)
        }
    }

    @Test
    fun aPendingMissedSessionPreventsCompletionAfterTheLastSessionWasPerformed() {
        val schedule = skeleton(listOf(phase("base", listOf(training("Pull"), training("Legs")))))
        val run = run(schedule)
        val performed = performed(run, schedule, "Legs", start.plusDays(1))

        val projection = project(schedule, start.plusDays(2), performed = listOf(performed))

        assertThat(projection.pendingMissed.map { it.name }).containsExactly("Pull")
        assertThat(projection.isComplete).isEqualTo(false)
    }

    @Test
    fun endingAForeverPhaseCompletesTheFixedRunByDroppingItsRemainingSessions() {
        val schedule = skeleton(listOf(phase("running", listOf(training("Run")), PhaseLength.Forever)))
        val original = project(schedule, start)
        val plan = requirePlan(original, ScheduleIntent.EndPhase("running"), start)

        val ended = project(schedule, start, decisions = plan.decisions)

        assertThat(plan.completesRun).isEqualTo(true)
        assertThat(ended.isComplete).isEqualTo(true)
        assertThat(ended.sessions).isEqualTo(emptyList())
    }

    @Test
    fun everyPhaseActionCanBeUndoneToTheExactPreviousProjection() {
        val schedule =
            skeleton(
                listOf(
                    phase("base", listOf(training("Base 1"), training("Base 2")), PhaseLength.Repeat(2)),
                    phase("peak", listOf(training("Peak"))),
                ),
            )
        val original = project(schedule, start)
        val intents =
            listOf(
                ScheduleIntent.EndPhase("base"),
                ScheduleIntent.SkipPhase("peak"),
                ScheduleIntent.RepeatPhase("base"),
            )

        intents.forEachIndexed { index, intent ->
            val plan = requirePlan(original, intent, start, 10_000 + index)
            val changed = project(schedule, start, decisions = plan.decisions)
            val undone =
                project(
                    schedule,
                    start,
                    decisions = plan.decisions.filterNot { it.id in plan.inverse.decisionIds },
                )

            assertThat(changed).isNotEqualTo(original)
            assertThat(undone).isEqualTo(original)
        }
    }
}
