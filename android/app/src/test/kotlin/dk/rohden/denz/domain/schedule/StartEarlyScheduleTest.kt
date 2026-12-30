package dk.rohden.denz.domain.schedule

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import dk.rohden.denz.domain.program.PhaseLength
import org.junit.Test
import java.time.LocalDate

/** The start-early and start-ahead scenarios, with the date of every later session. */
class StartEarlyScheduleTest : ScheduleIntentsTestFixture() {
    private val monday = start
    private val tuesday = start.plusDays(1)
    private val wednesday = start.plusDays(2)
    private val thursday = start.plusDays(3)
    private val friday = start.plusDays(4)
    private val saturday = start.plusDays(5)
    private val sunday = start.plusDays(6)

    /** First (Mon), rest, rest (Wed), Pull (Thu), rest, Legs (Sat), rest, Next (Mon). */
    private fun week() =
        skeleton(
            listOf(
                phase(
                    days =
                        listOf(
                            training("First"),
                            rest(),
                            rest(),
                            training("Pull"),
                            rest(),
                            training("Legs"),
                            rest(),
                            training("Next"),
                        ),
                ),
            ),
        )

    private val schedule = week()
    private val first = done("First", monday)
    private val planned =
        listOf("First" to monday, "Pull" to thursday, "Legs" to saturday, "Next" to monday.plusDays(7))

    @Test
    fun trainingADayEarlyOnARestDayMovesEveryLaterSessionToFollowFromToday() {
        assertThat(dates(project(schedule, wednesday, listOf(first)))).isEqualTo(planned)

        val started = project(schedule, wednesday, listOf(first, done("Pull", wednesday)))

        assertThat(dates(started))
            .containsExactly("First" to monday, "Pull" to wednesday, "Legs" to friday, "Next" to sunday)
        assertThat(restDates(started)).containsExactly(tuesday, thursday, saturday)
    }

    @Test
    fun trainingEarlyAfterPushingTheNextSessionFollowsFromToday() {
        val original = project(schedule, wednesday, listOf(first))
        val pull = original.sessions.single { it.name == "Pull" }
        val plan = requirePlan(original, ScheduleIntent.Push(pull.occurrence, ScheduleScope.SESSION), wednesday)
        assertThat(dates(project(schedule, wednesday, listOf(first), plan.decisions)))
            .containsExactly("First" to monday, "Pull" to friday, "Legs" to sunday, "Next" to monday.plusDays(8))

        val started = project(schedule, wednesday, listOf(first, done("Pull", wednesday)), plan.decisions)

        assertThat(dates(started))
            .containsExactly("First" to monday, "Pull" to wednesday, "Legs" to friday, "Next" to sunday)
    }

    @Test
    fun aDiscardedEarlyWorkoutReturnsEveryDate() {
        project(schedule, wednesday, listOf(first, done("Pull", wednesday)))

        val discarded = project(schedule, wednesday, listOf(first))

        assertThat(dates(discarded)).isEqualTo(planned)
        assertThat(restDates(discarded))
            .containsExactly(tuesday, wednesday, friday, sunday)
    }

    @Test
    fun theFirstSessionDoneEarlyOrLateSetsEveryLaterDate() {
        val early = project(schedule, monday.minusDays(2), listOf(done("First", monday.minusDays(2))))
        assertThat(dates(early))
            .containsExactly(
                "First" to monday.minusDays(2),
                "Pull" to tuesday,
                "Legs" to thursday,
                "Next" to saturday,
            )
        assertThat(early.startDate).isEqualTo(monday.minusDays(2))

        val late = project(schedule, tuesday, listOf(done("First", tuesday)))
        assertThat(dates(late))
            .containsExactly("First" to tuesday, "Pull" to friday, "Legs" to sunday, "Next" to monday.plusDays(8))
    }

    @Test
    fun startingEarlyBeforeTheFirstDayWhichIsARestDayFollowsFromToday() {
        val resting = skeleton(listOf(phase(days = listOf(rest(), training("Pull"), rest(), training("Legs")))))
        val today = monday.minusDays(2)

        val started = project(resting, today, listOf(performed(run(resting), resting, "Pull", today)))

        assertThat(dates(started)).containsExactly("Pull" to today, "Legs" to monday)
        assertThat(started.startDate).isEqualTo(today)
    }

    @Test
    fun performingALaterSessionLeavesTheMissedOneAndEveryLaterDate() {
        val records = listOf(first, done("Legs", saturday))

        val projection = project(schedule, saturday, records)

        assertThat(dates(projection)).isEqualTo(planned)
        assertThat(projection.pendingMissed.map { it.name to it.date }).containsExactly("Pull" to thursday)
    }

    @Test
    fun anOlderRecordForALaterSessionMovesNothingBeforeAnEarlierPerformedOrMissedOne() {
        val performedLate = project(schedule, sunday, listOf(first, done("Pull", friday), done("Legs", tuesday)))
        assertThat(dates(performedLate))
            .containsExactly("First" to monday, "Pull" to friday, "Legs" to tuesday, "Next" to sunday)

        val missed = project(schedule, sunday, listOf(first, done("Legs", tuesday)))
        assertThat(dates(missed))
            .containsExactly("First" to monday, "Pull" to thursday, "Legs" to tuesday, "Next" to saturday)
    }

    @Test
    fun aRestartedRunIgnoresTheEarlierRunsRecords() {
        val earlier = done("Pull", wednesday)
        val restarted =
            ProgramRun(
                "second",
                schedule.programId,
                java.time.Instant.EPOCH
                    .plusSeconds(1),
                saturday,
            )

        val projection =
            ScheduleProjector.project(
                schedule,
                restarted,
                friday,
                friday.plusDays(40),
                zone,
                performed = listOf(earlier),
            )

        assertThat(dates(projection))
            .containsExactly(
                "First" to saturday,
                "Pull" to saturday.plusDays(3),
                "Legs" to saturday.plusDays(5),
                "Next" to saturday.plusDays(7),
            )
    }

    @Test
    fun movingSkippedOverSessionsPutsThemAfterTheStartedOneInPlannedSpacing() {
        val plan = startAhead("Legs", StartAheadChoice.MOVE_SKIPPED_OVER)

        val after = project(schedule, wednesday, listOf(first, done("Legs", wednesday)), plan.decisions)

        assertThat(dates(after))
            .containsExactly("First" to monday, "Legs" to wednesday, "Pull" to friday, "Next" to sunday)
        assertThat(restDates(after)).containsExactly(tuesday, thursday, saturday)
    }

    @Test
    fun skippingThemKeepsTheirDateAndTheSessionAfterFollowsFromToday() {
        val plan = startAhead("Legs", StartAheadChoice.SKIP_SKIPPED_OVER)

        val after = project(schedule, wednesday, listOf(first, done("Legs", wednesday)), plan.decisions)

        assertThat(after.sessions.map { Triple(it.name, it.date, it.status) })
            .containsExactly(
                Triple("First", monday, SessionStatus.DONE),
                Triple("Legs", wednesday, SessionStatus.DONE),
                Triple("Pull", thursday, SessionStatus.SKIPPED),
                Triple("Next", friday, SessionStatus.PLANNED),
            )
        assertThat(restDates(after)).containsExactly(tuesday, thursday)
        assertThat(after.pendingMissed).isEqualTo(emptyList())
        // Undo removes the decisions, and every date is back.
        assertThat(dates(project(schedule, wednesday, listOf(first)))).isEqualTo(planned)
    }

    @Test
    fun skippingSeveralSessionsAcrossAPhaseGapKeepsCompletionAndCurrentPhaseRight() {
        val phased =
            skeleton(
                listOf(
                    phase("base", listOf(training("A"), training("B"), training("C")), gapDays = 3),
                    phase("peak", listOf(training("D"), rest(), training("E")), PhaseLength.Once),
                ),
            )
        val records = listOf(performed(run(phased), phased, "A", monday))
        val original = project(phased, tuesday, records)
        val target = original.sessions.single { it.name == "D" }
        val plan =
            requirePlan(
                original,
                ScheduleIntent.StartAhead(target.occurrence, StartAheadChoice.SKIP_SKIPPED_OVER),
                tuesday,
            )

        val after =
            project(
                phased,
                tuesday,
                records + performed(run(phased), phased, "D", tuesday),
                plan.decisions,
            )

        assertThat(dates(after))
            .containsExactly(
                "A" to monday,
                "D" to tuesday,
                "B" to tuesday,
                "C" to wednesday,
                "E" to thursday,
            )
        assertThat(after.currentPhaseId).isEqualTo("peak")
        assertThat(after.isComplete).isEqualTo(false)
        val finished =
            project(
                phased,
                friday,
                records +
                    performed(run(phased), phased, "D", tuesday) +
                    performed(run(phased), phased, "E", friday),
                plan.decisions,
            )
        assertThat(finished.isComplete).isEqualTo(true)
        assertThat(project(phased, tuesday, records, emptyList())).isEqualTo(original)
    }

    @Test
    fun skippingAMovedSessionLaterChangesNoOtherDate() {
        val move = startAhead("Legs", StartAheadChoice.MOVE_SKIPPED_OVER)
        val records = listOf(first, done("Legs", wednesday))
        val moved = project(schedule, wednesday, records, move.decisions)
        val pull = moved.sessions.single { it.name == "Pull" }
        val skip = requirePlan(moved, ScheduleIntent.Skip(pull.occurrence, ScheduleScope.SESSION), wednesday, 2)
        // A later action has a later instant than the start, unlike the skips of "Skip them".
        val later = skip.decisions.map { (it as Decision.SkipSession).copy(createdAt = it.createdAt.plusSeconds(60)) }

        val skipped = project(schedule, wednesday, records, move.decisions + later)

        assertThat(dates(skipped)).isEqualTo(dates(moved))
    }

    private fun startAhead(
        name: String,
        choice: StartAheadChoice,
    ): ScheduleIntentPlan {
        val original = project(schedule, wednesday, listOf(first))
        val target = original.sessions.single { it.name == name }
        return requirePlan(original, ScheduleIntent.StartAhead(target.occurrence, choice), wednesday)
    }

    private fun done(
        name: String,
        date: LocalDate,
    ) = performed(run(schedule), schedule, name, date)

    private fun dates(projection: Projection) = projection.sessions.map { it.name to it.date }

    private fun restDates(projection: Projection) =
        projection.entries
            .filterIsInstance<ProjectionEntry.Rest>()
            .map { it.date }
            .filter { it.isBefore(monday.plusDays(7)) }
}
