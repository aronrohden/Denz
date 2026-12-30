package dk.rohden.denz.domain.schedule

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import dk.rohden.denz.domain.program.PhaseLength
import org.junit.Test
import java.time.LocalDate

/** Plan edits while a program is running. */
class SchedulePlanEditTest : ScheduleIntentsTestFixture() {
    private val push = training("Push")
    private val pull = training("Pull")
    private val legs = training("Legs")

    @Test
    fun anEndedPhaseStaysEndedWhenItsFirstDroppedDayIsDeleted() {
        val schedule =
            skeleton(
                listOf(
                    phase("base", listOf(push, pull, legs), PhaseLength.Repeat(4)),
                    phase("peak", listOf(training("Peak"))),
                ),
            )
        val done =
            listOf(
                record(schedule, "base", 0, "Push", jan(4)),
                record(schedule, "base", 0, "Pull", jan(5)),
                record(schedule, "base", 0, "Legs", jan(6)),
                record(schedule, "base", 1, "Push", jan(7)),
            )
        val before = project(schedule, jan(8), performed = done)
        val end = requirePlan(before, ScheduleIntent.EndPhase("base"), jan(8)).decisions
        val edited = schedule.withDays("base", listOf(push, legs))

        val ended = project(schedule, jan(8), performed = done, decisions = end)
        val deleted = project(edited, jan(8), performed = done, decisions = end)

        assertThat(deleted.dated())
            .containsExactly(
                Triple("Push", 0, jan(4)),
                Triple("Legs", 0, jan(6)),
                Triple("Push", 1, jan(7)),
                Triple("Peak", 0, jan(8)),
            )
        assertThat(deleted.sessions.first { it.name == "Peak" }.date)
            .isEqualTo(ended.sessions.first { it.name == "Peak" }.date)
        assertThat(deleted.sessions[2].status).isEqualTo(SessionStatus.DONE)
        assertThat(deleted.phases.first().ended).isTrue()
        assertThat(deleted.isComplete).isFalse()
        val finished =
            project(edited, jan(8), performed = done + record(edited, "peak", 0, "Peak", jan(8)), decisions = end)
        assertThat(finished.isComplete).isTrue()
    }

    @Test
    fun anEndedIterationKeepsOnlyItsPerformedAndSkippedSessionsWhenTheCutoffDayIsDeleted() {
        val double = training("Run", "Lift")
        val schedule = skeleton(listOf(phase("base", listOf(double, pull, legs), PhaseLength.Repeat(2))))
        val done = listOf(record(schedule, "base", 0, "Run", jan(4)))
        val run = OccurrenceKey(run(schedule).id, SlotKey("base", 0, "run"), "Lift")
        val decisions =
            listOf(
                Decision.SkipSession("skip", java.time.Instant.EPOCH, run, jan(4), jan(4)),
                Decision.EndPhase("end", java.time.Instant.EPOCH, SlotKey("base", 0, "pull"), jan(5)),
            )
        val added = legs.copy(id = "arms", sessions = listOf(ScheduleSession("Arms", "Arms", null)))

        val projection =
            project(
                schedule.withDays("base", listOf(double, added, legs)),
                jan(5),
                performed = done,
                decisions = decisions,
            )

        assertThat(projection.sessions.map { it.name to it.status })
            .containsExactly("Run" to SessionStatus.DONE, "Lift" to SessionStatus.SKIPPED)
        assertThat(projection.endDate).isEqualTo(jan(4))
        assertThat(projection.isComplete).isTrue()
    }

    @Test
    fun aDayAddedToThePastDoesNotBlockCompletion() {
        val schedule = skeleton(listOf(phase("base", listOf(push, pull, legs))))
        val edited = schedule.withDays("base", listOf(push, addedOn("Arms", jan(6)), pull, legs))
        val done = listOf(record(schedule, "base", 0, "Push", jan(4)), record(schedule, "base", 0, "Pull", jan(5)))

        val open = project(edited, jan(6), performed = done)
        val finished = project(edited, jan(6), performed = done + record(schedule, "base", 0, "Legs", jan(6)))

        assertThat(open.dated())
            .containsExactly(Triple("Push", 0, jan(4)), Triple("Pull", 0, jan(5)), Triple("Legs", 0, jan(6)))
        assertThat(open.phases.single().unresolvedSessionCount).isEqualTo(1L)
        assertThat(open.isComplete).isFalse()
        assertThat(finished.dated()).isEqualTo(open.dated())
        assertThat(finished.endDate).isEqualTo(jan(6))
        assertThat(finished.isComplete).isTrue()
    }

    @Test
    fun endingAPhaseIgnoresADayAddedToThePast() {
        val schedule = skeleton(listOf(phase("base", listOf(push, pull, legs))))
        val edited = schedule.withDays("base", listOf(push, addedOn("Arms", jan(6)), pull, legs))
        val done = listOf(record(schedule, "base", 0, "Push", jan(4)), record(schedule, "base", 0, "Pull", jan(5)))
        val open = project(edited, jan(6), performed = done)

        val end = requirePlan(open, ScheduleIntent.EndPhase("base"), jan(6))

        assertThat((end.decisions.single() as Decision.EndPhase).firstDroppedSlot.dayId).isEqualTo("legs")
        val ended = project(edited, jan(6), performed = done, decisions = end.decisions)
        assertThat(ended.dated()).containsExactly(Triple("Push", 0, jan(4)), Triple("Pull", 0, jan(5)))
        assertThat(ended.isComplete).isTrue()
    }

    @Test
    fun aPhaseWhoseDaysWereAllReplacedContinuesWithTheNextRepeat() {
        val schedule = skeleton(listOf(phase("base", listOf(push, pull), PhaseLength.Repeat(4))))
        val edited =
            schedule.withDays("base", listOf(addedOn("Upper", jan(10)), addedOn("Lower", jan(10))))
        val done = twoRepeats(schedule)

        val replaced = project(edited, jan(10), performed = done)

        assertThat(replaced.dated())
            .containsExactly(
                Triple("Upper", 2, jan(10)),
                Triple("Lower", 2, jan(11)),
                Triple("Upper", 3, jan(12)),
                Triple("Lower", 3, jan(13)),
            )
        assertThat(replaced.sessions.none { it.status == SessionStatus.MISSED }).isTrue()
        assertThat(replaced.endDate).isEqualTo(jan(13))
        assertThat(replaced.isComplete).isFalse()

        // A record on a new day does not count for the repeat the phase continues with.
        val upper = record(edited, "base", 2, "Upper", jan(10))
        val trained = project(edited, jan(10), performed = done + upper)
        assertThat(trained.dated()).isEqualTo(replaced.dated())
        assertThat(trained.sessions.first().status).isEqualTo(SessionStatus.DONE)
        assertThat(trained.isComplete).isFalse()

        val all =
            done + upper + record(edited, "base", 2, "Lower", jan(11)) +
                record(edited, "base", 3, "Upper", jan(12)) + record(edited, "base", 3, "Lower", jan(13))
        val finished = project(edited, jan(13), performed = all)
        assertThat(finished.dated()).isEqualTo(replaced.dated())
        assertThat(finished.isComplete).isTrue()
    }

    @Test
    fun aReplacedPhaseWithNothingPerformedInItStartsWithItsFirstRepeat() {
        val schedule =
            skeleton(
                listOf(
                    phase("warmup", listOf(push)),
                    phase("base", listOf(addedOn("Upper", jan(10))), PhaseLength.Repeat(2)),
                ),
            )
        val done = listOf(record(schedule, "warmup", 0, "Push", jan(4)))

        val projection = project(schedule, jan(10), performed = done)

        assertThat(projection.dated())
            .containsExactly(Triple("Push", 0, jan(4)), Triple("Upper", 0, jan(10)), Triple("Upper", 1, jan(11)))
        assertThat(projection.isComplete).isFalse()
    }

    @Test
    fun aReplacedPhaseWithoutARepeatLeftOnlyKeepsItsGap() {
        val schedule =
            skeleton(
                listOf(
                    phase("base", listOf(push, pull), PhaseLength.Repeat(2), gapDays = 2),
                    phase("peak", listOf(legs)),
                ),
            )
        val edited = schedule.withDays("base", listOf(addedOn("Upper", jan(10))))
        val done = twoRepeats(schedule)

        val projection = project(edited, jan(10), performed = done)

        assertThat(projection.dated()).containsExactly(Triple("Legs", 0, jan(12)))
        assertThat(projection.isComplete).isFalse()
        val finished = project(edited, jan(12), performed = done + record(edited, "peak", 0, "Legs", jan(12)))
        assertThat(finished.isComplete).isTrue()
    }

    private fun twoRepeats(schedule: ScheduleSkeleton) =
        listOf(
            record(schedule, "base", 0, "Push", jan(4)),
            record(schedule, "base", 0, "Pull", jan(5)),
            record(schedule, "base", 1, "Push", jan(6)),
            record(schedule, "base", 1, "Pull", jan(7)),
        )

    private fun jan(day: Int): LocalDate = LocalDate.of(2027, 1, day)

    private fun addedOn(
        session: String,
        date: LocalDate,
    ) = training(session).copy(createdAt = date.atStartOfDay(zone).toInstant())

    private fun ScheduleSkeleton.withDays(
        phaseId: String,
        days: List<ScheduleDay>,
    ) = copy(phases = phases.map { if (it.id == phaseId) it.copy(days = days) else it })

    /** A record of the session in the named repeat, on the day that holds a session of that name. */
    private fun record(
        schedule: ScheduleSkeleton,
        phaseId: String,
        iteration: Int,
        session: String,
        date: LocalDate,
    ): Performed {
        val day =
            schedule.phases
                .first { it.id == phaseId }
                .days
                .first { value -> value.sessions.any { it.id == session } }
        return Performed(
            occurrence = OccurrenceKey(run(schedule).id, SlotKey(phaseId, iteration, day.id), session),
            programId = schedule.programId,
            logId = "log-$phaseId-$iteration-$session",
            startedAt = date.atTime(8, 0).atZone(zone).toInstant(),
            zoneId = zone.id,
            state = PerformedState.COMPLETED,
            displayName = session,
            programName = schedule.programName,
        )
    }

    private fun Projection.dated() = sessions.map { Triple(it.name, it.position.iteration, it.date) }
}
