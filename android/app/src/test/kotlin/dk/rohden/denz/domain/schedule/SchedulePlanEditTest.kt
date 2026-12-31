package dk.rohden.denz.domain.schedule

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import dk.rohden.denz.domain.program.PhaseLength
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import kotlin.random.Random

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
                Decision.SkipSession("skip", Instant.EPOCH, run, jan(4), jan(4)),
                Decision.EndPhase("end", Instant.EPOCH, SlotKey("base", 0, "pull"), jan(5)),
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
    fun aReplacedPhaseWithoutARepeatLeftSchedulesItsLastRepeatBeforeTheGap() {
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

        assertThat(projection.dated()).containsExactly(Triple("Upper", 1, jan(10)), Triple("Legs", 0, jan(13)))
        assertThat(projection.isComplete).isFalse()
        val all =
            done + record(edited, "base", 1, "Upper", jan(10)) + record(edited, "peak", 0, "Legs", jan(13))
        assertThat(project(edited, jan(13), performed = all).isComplete).isTrue()
    }

    @Test
    fun aNewSessionLeftOpenStaysMissedWhenTheNextPhaseIsStarted() {
        val schedule = skeleton(listOf(phase("base", listOf(push, pull)), phase("peak", listOf(legs))))
        val edited = schedule.withDays("base", listOf(addedOn("Upper", jan(10)), addedOn("Lower", jan(10))))
        val done =
            listOf(
                record(schedule, "base", 0, "Push", jan(4)),
                record(schedule, "base", 0, "Pull", jan(5)),
                record(edited, "base", 0, "Upper", jan(10)),
                record(edited, "peak", 0, "Legs", jan(12)),
            )

        val projection = project(edited, jan(12), performed = done)

        assertThat(projection.dated())
            .containsExactly(Triple("Upper", 0, jan(10)), Triple("Lower", 0, jan(11)), Triple("Legs", 0, jan(12)))
        assertThat(projection.sessions[1].status).isEqualTo(SessionStatus.MISSED)
        assertThat(projection.isComplete).isFalse()
    }

    @Test
    fun aSingleRunReplacedWhilePartlyPerformedSchedulesTheNewDaysOnce() {
        val schedule = skeleton(listOf(phase("base", listOf(push, pull))))
        val edited = schedule.withDays("base", listOf(addedOn("Upper", jan(5)), addedOn("Lower", jan(5))))
        val done = listOf(record(schedule, "base", 0, "Push", jan(4)))

        val replaced = project(edited, jan(5), performed = done)

        assertThat(replaced.dated()).containsExactly(Triple("Upper", 0, jan(5)), Triple("Lower", 0, jan(6)))
        assertThat(replaced.endDate).isEqualTo(jan(6))
        assertThat(replaced.isComplete).isFalse()
        val all = done + record(edited, "base", 0, "Upper", jan(5)) + record(edited, "base", 0, "Lower", jan(6))
        assertThat(project(edited, jan(6), performed = all).isComplete).isTrue()
    }

    @Test
    fun aPhaseReplacedDuringItsLastRepeatSchedulesThatRepeatAgain() {
        val schedule = skeleton(listOf(phase("base", listOf(push, pull), PhaseLength.Repeat(2))))
        val edited = schedule.withDays("base", listOf(addedOn("Upper", jan(7))))

        val replaced = project(edited, jan(7), performed = twoRepeats(schedule).dropLast(1))

        assertThat(replaced.dated()).containsExactly(Triple("Upper", 1, jan(7)))
        assertThat(replaced.isComplete).isFalse()
    }

    @Test
    fun replacingAFinishedPhaseAfterTheNextOneStartedMovesNothing() {
        val schedule =
            skeleton(
                listOf(phase("base", listOf(push, pull), gapDays = 1), phase("peak", listOf(legs, training("Arms")))),
            )
        val done =
            listOf(
                record(schedule, "base", 0, "Push", jan(4)),
                record(schedule, "base", 0, "Pull", jan(5)),
                record(schedule, "peak", 0, "Legs", jan(7)),
            )
        val edited = schedule.withDays("base", listOf(addedOn("Upper", jan(8))))

        val before = project(schedule, jan(8), performed = done)
        val replaced = project(edited, jan(8), performed = done)

        assertThat(replaced.dated()).containsExactly(Triple("Legs", 0, jan(7)), Triple("Arms", 0, jan(8)))
        assertThat(replaced.dated()).isEqualTo(before.dated().filter { it.first == "Legs" || it.first == "Arms" })
        assertThat(replaced.isComplete).isFalse()
        val all = done + record(edited, "peak", 0, "Arms", jan(8))
        assertThat(project(edited, jan(8), performed = all).isComplete).isTrue()
    }

    @Test
    fun aLaterPhaseStartedAfterTheReplacementDoesNotDropTheNewDays() {
        val schedule = skeleton(listOf(phase("base", listOf(push, pull)), phase("peak", listOf(legs))))
        val edited = schedule.withDays("base", listOf(addedOn("Upper", jan(5))))
        val done =
            listOf(record(schedule, "base", 0, "Push", jan(4)), record(schedule, "peak", 0, "Legs", jan(5)))

        val replaced = project(edited, jan(5), performed = done)

        assertThat(replaced.dated().map { it.first }).containsExactly("Upper", "Legs")
        assertThat(replaced.isComplete).isFalse()
    }

    @Test
    fun aLaterPhaseStartedAfterwardsLeavesUntouchedNewSessionsMissed() {
        val schedule = skeleton(listOf(phase("base", listOf(push, pull)), phase("peak", listOf(legs))))
        val edited = schedule.withDays("base", listOf(addedOn("Upper", jan(5)), addedOn("Lower", jan(5))))
        val done = listOf(record(schedule, "base", 0, "Push", jan(4)), record(edited, "peak", 0, "Legs", jan(7)))

        val projection = project(edited, jan(7), performed = done)

        assertThat(projection.dated())
            .containsExactly(Triple("Upper", 0, jan(5)), Triple("Lower", 0, jan(6)), Triple("Legs", 0, jan(7)))
        assertThat(projection.pendingMissed.map { it.name }).containsExactly("Upper", "Lower")
        assertThat(projection.isComplete).isFalse()
    }

    @Test
    fun aLaterPhaseStartedEarlierOnTheDayOfTheReplacementMakesThePhaseFinished() {
        val schedule = skeleton(listOf(phase("base", listOf(push)), phase("peak", listOf(legs, training("Arms")))))
        val noon = jan(5).atTime(12, 0).atZone(zone).toInstant()
        val edited = schedule.withDays("base", listOf(training("Upper").copy(createdAt = noon)))
        // Records start at 08:00, before the new day was added at noon.
        val done = listOf(record(schedule, "base", 0, "Push", jan(4)), record(schedule, "peak", 0, "Legs", jan(5)))

        val projection = project(edited, jan(5), performed = done)

        assertThat(projection.dated()).containsExactly(Triple("Legs", 0, jan(5)), Triple("Arms", 0, jan(6)))
    }

    @Test
    fun aLastRepeatThatWasOnlySkippedIsNotUsedUp() {
        val schedule =
            skeleton(listOf(phase("base", listOf(push), PhaseLength.Repeat(2)), phase("peak", listOf(legs))))
        val last = OccurrenceKey(run(schedule).id, SlotKey("base", 1, "push"), "Push")
        val done = listOf(record(schedule, "base", 0, "Push", jan(4)), record(schedule, "peak", 0, "Legs", jan(6)))
        val edited = schedule.withDays("base", listOf(addedOn("Upper", jan(7))))

        val replaced = project(edited, jan(7), performed = done, decisions = listOf(skip(last, jan(5))))

        assertThat(replaced.dated().first { it.first == "Upper" }).isEqualTo(Triple("Upper", 1, jan(7)))
        assertThat(replaced.isComplete).isFalse()
    }

    @Test
    fun aFixedPhaseEndedAfterItsDaysWereReplacedKeepsTheSkippedNewSession() =
        assertEndingAReplacedPhaseKeepsTheSkippedNewSession(PhaseLength.Repeat(2), iteration = 1)

    @Test
    fun aForeverPhaseEndedAfterItsDaysWereReplacedKeepsTheSkippedNewSession() =
        assertEndingAReplacedPhaseKeepsTheSkippedNewSession(PhaseLength.Forever, iteration = 0)

    private fun assertEndingAReplacedPhaseKeepsTheSkippedNewSession(
        length: PhaseLength,
        iteration: Int,
    ) {
        val schedule = skeleton(listOf(phase("base", listOf(push, pull), length), phase("peak", listOf(legs))))
        val edited = schedule.withDays("base", listOf(addedOn("Upper", jan(8)), addedOn("Lower", jan(8))))
        val done = listOf(record(schedule, "base", 0, "Push", jan(4)), record(schedule, "base", 0, "Pull", jan(5)))
        val upper = OccurrenceKey(run(schedule).id, SlotKey("base", iteration, "upper"), "Upper")
        val at = jan(8).atTime(10, 0).atZone(zone).toInstant()
        val decisions =
            listOf(
                Decision.SkipSession("skip", at, upper, jan(8), jan(8)),
                Decision.EndPhase("end", at.plusSeconds(60), SlotKey("base", iteration, "lower"), jan(8)),
            )

        val ended = project(edited, jan(8), performed = done, decisions = decisions)

        assertThat(ended.dated()).containsExactly(Triple("Upper", iteration, jan(8)), Triple("Legs", 0, jan(9)))
        assertThat(ended.sessions.map { it.status })
            .containsExactly(SessionStatus.SKIPPED, SessionStatus.PLANNED)
        assertThat(ended.phases.first().ended).isTrue()
        assertThat(ended.isComplete).isFalse()
        val all = done + record(edited, "peak", 0, "Legs", jan(9))
        assertThat(project(edited, jan(9), performed = all, decisions = decisions).isComplete).isTrue()
    }

    @Test
    fun replacingAnEndedPhaseWithPerformedSessionsMovesNothing() = assertReplacingAnEndedPhaseMovesNothing(false)

    @Test
    fun replacingAnEndedPhaseWithOnlySkippedSessionsMovesNothing() = assertReplacingAnEndedPhaseMovesNothing(true)

    private fun assertReplacingAnEndedPhaseMovesNothing(skipped: Boolean) {
        val schedule =
            skeleton(listOf(phase("base", listOf(push, pull), PhaseLength.Repeat(3)), phase("peak", listOf(legs))))
        val first = listOf(record(schedule, "base", 0, "Push", jan(4)), record(schedule, "base", 0, "Pull", jan(5)))
        val done = if (skipped) emptyList() else first
        val skips =
            if (skipped) {
                first.map { skip(checkNotNull(it.occurrence), jan(if (it.displayName == "Push") 4 else 5)) }
            } else {
                emptyList()
            }
        val open = project(schedule, jan(5), performed = done, decisions = skips)
        val decisions = skips + requirePlan(open, ScheduleIntent.EndPhase("base"), jan(5)).decisions
        val edited = schedule.withDays("base", listOf(addedOn("Upper", jan(8))))

        val before = project(schedule, jan(8), performed = done, decisions = decisions)
        val replaced = project(edited, jan(8), performed = done, decisions = decisions)

        val legsBefore = before.sessions.single { it.name == "Legs" }
        val legsAfter = replaced.sessions.single()
        assertThat(legsAfter.name to legsAfter.date).isEqualTo("Legs" to legsBefore.date)
        assertThat(replaced.phases.first().ended).isTrue()
        assertThat(replaced.isComplete).isFalse()
        val all = done + record(edited, "peak", 0, "Legs", jan(8))
        assertThat(project(edited, jan(8), performed = all, decisions = decisions).isComplete).isTrue()
    }

    @Test
    fun replacingTheDaysOfAFinishedOrEndedPhaseNeverMovesALaterPhase() {
        repeat(500) { seed ->
            val random = Random(seed)
            val days = (0 until random.nextInt(1, 5)).map { training("Base $it") }
            val repeats = random.nextInt(2, 5)
            val schedule =
                skeleton(
                    listOf(
                        phase("base", days, PhaseLength.Repeat(repeats), gapDays = random.nextInt(4)),
                        phase("peak", listOf(legs, training("Arms")), PhaseLength.Repeat(random.nextInt(1, 3))),
                    ),
                )
            val ended = random.nextBoolean()
            val count = if (ended) random.nextInt(days.size * repeats) else days.size * repeats
            val base =
                (0 until count).map { index ->
                    record(schedule, "base", index / days.size, "Base ${index % days.size}", jan(4 + index))
                }
            val skipped = if (ended) base.filter { random.nextBoolean() } else emptyList()
            val done = (base - skipped.toSet()).toMutableList()
            val skips =
                skipped.map { skip(checkNotNull(it.occurrence), it.startedAt.atZone(zone).toLocalDate()) }
            val today = jan(4 + count)
            val decisions = skips.toMutableList<Decision>()
            if (ended) {
                val open = project(schedule, today, performed = done, decisions = skips)
                decisions += requirePlan(open, ScheduleIntent.EndPhase("base"), today).decisions
            } else {
                done += record(schedule, "peak", 0, "Legs", today.plusDays(4))
            }
            val editDay = today.plusDays(random.nextLong(5, 8))
            val edited = schedule.withDays("base", listOf(addedOn("Upper", editDay), addedOn("Lower", editDay)))

            fun peak(value: ScheduleSkeleton) =
                project(value, editDay, performed = done, decisions = decisions)
                    .sessions
                    .filter { it.position.phaseId == "peak" }
                    .map { it.occurrence to it.date }

            assertThat(peak(edited), "seed $seed").isEqualTo(peak(schedule))
        }
    }

    @Test(timeout = 30_000)
    fun replacingAPhaseWithTheMostRepeatsKeepsCountingItsSessions() {
        val days = (0 until 60).map { training("Day $it") }
        val schedule =
            skeleton(listOf(phase("base", days, PhaseLength.Repeat(10_000)), phase("peak", listOf(legs))))
        val replacement = (0 until 60).map { addedOn("New $it", jan(10)) }
        val edited = schedule.withDays("base", replacement)
        val done = listOf(record(schedule, "base", 9_998, "Day 0", jan(4)))
        val end = Decision.EndPhase("end", Instant.EPOCH, SlotKey("base", 9_999, "day 0"), jan(5))

        val open = project(edited, jan(10), performed = done)
        val ended = project(edited, jan(10), performed = done, decisions = listOf(end))

        assertThat(open.phases.first().unresolvedSessionCount).isEqualTo(60L)
        assertThat(
            open.sessions
                .first()
                .position.iteration,
        ).isEqualTo(9_999)
        assertThat(ended.phases.first().unresolvedSessionCount).isEqualTo(0L)
        assertThat(ended.sessions.map { it.name }).containsExactly("Legs")
    }

    @Test
    fun aPhaseTrainedBeforeItsPlannedStartAndThenReplacedKeepsItsRepeatsAndLaterDates() {
        val schedule = trainedEarly(PhaseLength.Repeat(3))
        val done = earlyRecords(schedule)
        val edited = schedule.withDays("base", listOf(addedOn("Upper", jan(7))))

        val before = projectEarly(schedule, jan(7), done)
        val replaced = projectEarly(edited, jan(7), done)

        assertThat(replaced.dated())
            .containsExactly(
                Triple("Intro", 0, jan(5)),
                Triple("Upper", 1, jan(7)),
                Triple("Upper", 2, jan(8)),
                Triple("Legs", 0, jan(9)),
            )
        assertThat(replaced.sessions.map { it.status })
            .containsExactly(SessionStatus.SKIPPED, SessionStatus.TODAY, SessionStatus.PLANNED, SessionStatus.PLANNED)
        assertThat(before.sessions.single { it.name == "Legs" }.date).isEqualTo(jan(11))
        assertThat(replaced.isComplete).isFalse()
    }

    @Test
    fun aFinishedPhaseTrainedBeforeItsPlannedStartAndThenReplacedMovesNothing() {
        val schedule = trainedEarly(PhaseLength.Once)
        val done = earlyRecords(schedule) + record(schedule, "peak", 0, "Legs", jan(7))
        val edited = schedule.withDays("base", listOf(addedOn("Upper", jan(8))))

        val before = projectEarly(schedule, jan(8), done)
        val replaced = projectEarly(edited, jan(8), done)

        assertThat(replaced.dated()).containsExactly(Triple("Intro", 0, jan(5)), Triple("Legs", 0, jan(7)))
        assertThat(replaced.dated())
            .isEqualTo(before.dated().filter { it.first == "Intro" || it.first == "Legs" })
        assertThat(replaced.sessions.map { it.status }).containsExactly(SessionStatus.SKIPPED, SessionStatus.DONE)
        assertThat(replaced.endDate).isEqualTo(jan(7))
        assertThat(replaced.isComplete).isTrue()
    }

    @Test
    fun aForeverPhaseTrainedBeforeItsPlannedStartAndThenReplacedContinuesFromTheEdit() {
        val schedule = trainedEarly(PhaseLength.Forever)
        val done = earlyRecords(schedule).take(1)
        val edited = schedule.withDays("base", listOf(addedOn("Upper", jan(6))))

        val replaced = projectEarly(edited, jan(6), done)

        assertThat(replaced.dated().take(3))
            .containsExactly(Triple("Intro", 0, jan(5)), Triple("Upper", 0, jan(6)), Triple("Upper", 1, jan(7)))
        assertThat(replaced.sessions[1].status).isEqualTo(SessionStatus.TODAY)
        assertThat(replaced.isComplete).isFalse()

        // Performing a new session does not start the phase over.
        val trained = projectEarly(edited, jan(6), done + record(edited, "base", 0, "Upper", jan(6)))
        assertThat(trained.dated()).isEqualTo(replaced.dated())
    }

    private fun trainedEarly(length: PhaseLength) =
        skeleton(
            listOf(
                phase("intro", listOf(training("Intro"))),
                phase("base", listOf(push, pull), length),
                phase("peak", listOf(legs)),
            ),
        )

    /** The base phase was planned to start on 12 January, and was trained on the 5th and 6th. */
    private fun earlyRecords(schedule: ScheduleSkeleton) =
        listOf(record(schedule, "base", 0, "Push", jan(5)), record(schedule, "base", 0, "Pull", jan(6)))

    private fun projectEarly(
        schedule: ScheduleSkeleton,
        today: LocalDate,
        performed: List<Performed>,
    ) = project(
        schedule,
        today,
        performed = performed,
        decisions = listOf(skip(OccurrenceKey(run(schedule).id, SlotKey("intro", 0, "intro"), "Intro"), jan(5))),
        startDay = jan(11),
    )

    private fun skip(
        occurrence: OccurrenceKey,
        date: LocalDate,
    ) = Decision.SkipSession("skip-$occurrence", Instant.EPOCH, occurrence, date, date)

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
