package dk.rohden.denz.domain.recovery

import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class TimedRecoveryCheckerTest {
    private val copenhagen = ZoneId.of("Europe/Copenhagen")
    private val newYork = ZoneId.of("America/New_York")
    private val inputs =
        RecoveryInputs.create(
            muscles = listOf(RecoveryMuscle(CHEST, "Chest", 48)),
            exerciseTags = mapOf("press" to listOf(CHEST)),
            crossProgramRecovery = true,
        )
    private val chest = inputs.musclesForExercise("press")

    @Test
    fun timedMomentsUseRealDurationAcrossCopenhagenSpringDst() {
        val date = LocalDate.of(2026, 3, 29)
        val earlier = session("run", "Intervals", "running", date, LocalTime.of(1, 30), copenhagen)
        val later = session("strength", "Legs", "Strength", date, LocalTime.of(3, 30), copenhagen)

        assertThat(later.moment.elapsedSince(earlier.moment)).isEqualTo(Duration.ofHours(1))
        assertThat(
            TimedRecoveryChecker
                .check(listOf(earlier, later), inputs)
                .conflicts
                .single()
                .elapsedMinutes,
        ).isEqualTo(60)
    }

    @Test
    fun timedMomentsUseRealDurationAcrossNewYorkFallDst() {
        val date = LocalDate.of(2026, 11, 1)
        val earlier = session("run", "Intervals", "running", date, LocalTime.of(0, 30), newYork)
        val later = session("strength", "Legs", "Strength", date, LocalTime.of(2, 30), newYork)

        assertThat(later.moment.elapsedSince(earlier.moment)).isEqualTo(Duration.ofHours(3))
        assertThat(
            TimedRecoveryChecker
                .check(listOf(earlier, later), inputs)
                .conflicts
                .single()
                .elapsedMinutes,
        ).isEqualTo(180)
    }

    @Test
    fun dateOnlyMomentsUseWholeCalendarDaysAndZeroOnTheSameDate() {
        val date = LocalDate.of(2026, 12, 22)
        val sameDay = Moment.dateOnly(date)
        val nextDay = Moment.dateOnly(date.plusDays(1))

        assertThat(sameDay.elapsedSince(sameDay)).isEqualTo(Duration.ZERO)
        assertThat(nextDay.elapsedSince(sameDay)).isEqualTo(Duration.ofHours(24))
        assertThat(Moment.at(date, LocalTime.of(18, 0), copenhagen).elapsedSince(sameDay))
            .isEqualTo(Duration.ZERO)
    }

    @Test
    fun crossProgramFindingsAreOnlyEmittedForDifferentProgramsAndCarryTheOtherProgramAndDate() {
        val date = LocalDate.of(2026, 12, 22)
        val sameProgramEarlier =
            session("run-1", "Earlier", "Run plan", date, LocalTime.of(6, 0), copenhagen, programId = "run-2")
        val otherProgramEarlier =
            session("run-2", "Intervals", "Run plan", date, LocalTime.of(7, 0), copenhagen, programId = "run-2")
        val later = session("legs", "Legs", "Strength", date, LocalTime.of(18, 0), copenhagen)

        val conflict =
            TimedRecoveryChecker
                .check(listOf(later, sameProgramEarlier, otherProgramEarlier), inputs)
                .conflicts
                .single()

        assertThat(conflict.key.kind).isEqualTo(ConflictKind.CROSS_PROGRAM)
        assertThat(conflict.key.otherProgramId).isEqualTo("run-2")
        assertThat(conflict.earlierSessionId).isEqualTo("run-2")
        assertThat(conflict.otherProgramName).isEqualTo("Run plan")
        assertThat(conflict.otherSessionName).isEqualTo("Intervals")
        assertThat(conflict.otherDate).isEqualTo(date)
        assertThat(conflict.otherTime).isEqualTo(LocalTime.of(7, 0))
        assertThat(conflict.elapsedMinutes).isEqualTo(11 * 60)

        assertThat(
            TimedRecoveryChecker
                .check(
                    listOf(sameProgramEarlier, sameProgramEarlier.copy(sessionId = "run-3")),
                    inputs,
                ).conflicts,
        ).isEmpty()
    }

    @Test
    fun onlyConflictsForTheRequestedLaterProgramAreReturned() {
        val date = LocalDate.of(2026, 12, 22)
        val first = session("run", "Intervals", "Run plan", date, LocalTime.of(7, 0), copenhagen)
        val second = session("legs", "Legs", "Strength", date, LocalTime.of(18, 0), copenhagen)

        val conflicts = TimedRecoveryChecker.check(listOf(first, second), inputs, laterProgramId = "strength")

        assertThat(conflicts.conflicts.single().laterSessionId).isEqualTo("legs")
        assertThat(TimedRecoveryChecker.check(listOf(first, second), inputs, laterProgramId = "run-plan").conflicts)
            .isEmpty()
    }

    @Test
    fun thirtyTwoMixedTimedAndDateOnlySessionsSortInOneConsistentOrder() {
        val sessions =
            (0 until 8).flatMap { dayIndex ->
                val date = LocalDate.of(2026, 12, 1).plusDays(dayIndex.toLong())
                listOf(
                    Moment.dateOnly(date),
                    Moment.at(date, LocalTime.of(6, 0), copenhagen),
                    Moment.at(date, LocalTime.NOON, copenhagen),
                    Moment.at(date, LocalTime.of(18, 0), copenhagen),
                ).mapIndexed { withinDay, moment ->
                    TimedRecoverySession(
                        programId = "program-${dayIndex * 4 + withinDay}",
                        programName = "Program ${dayIndex * 4 + withinDay}",
                        sessionId = "session-${dayIndex * 4 + withinDay}",
                        sessionName = null,
                        moment = moment,
                        muscles = chest,
                    )
                }
            }
        val expectedOrder = sessions.sortedWith(compareBy<TimedRecoverySession> { it.moment }.thenBy { it.programId })

        val report = TimedRecoveryChecker.check(sessions.reversed(), inputs)

        assertThat(report.conflicts.map { it.laterSessionId }).isEqualTo(expectedOrder.drop(1).map { it.sessionId })
        assertThat(
            expectedOrder.zipWithNext().all { (earlier, later) ->
                earlier.moment < later.moment
            },
        ).isEqualTo(true)
    }

    @Test
    fun offModeAndDisabledCrossProgramSettingReturnNoConflicts() {
        val date = LocalDate.of(2026, 12, 22)
        val sessions =
            listOf(
                session("run", "Intervals", "Run plan", date, LocalTime.of(7, 0), copenhagen),
                session("legs", "Legs", "Strength", date, LocalTime.of(18, 0), copenhagen),
            )

        assertThat(TimedRecoveryChecker.check(sessions, inputs.copy(mode = RecoveryMode.OFF)).conflicts).isEmpty()
        assertThat(TimedRecoveryChecker.check(sessions, inputs.copy(crossProgramRecovery = false)).conflicts).isEmpty()
    }

    private fun session(
        id: String,
        name: String,
        programName: String,
        date: LocalDate,
        time: LocalTime,
        zone: ZoneId,
        programId: String = programName.lowercase().replace(" ", "-"),
    ) = TimedRecoverySession(
        programId = programId,
        programName = programName,
        sessionId = id,
        sessionName = name,
        moment = Moment.at(date, time, zone),
        muscles = chest,
    )

    private companion object {
        const val CHEST = "chest"
    }
}
