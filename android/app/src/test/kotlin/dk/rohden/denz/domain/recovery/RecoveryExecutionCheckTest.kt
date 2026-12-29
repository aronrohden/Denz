package dk.rohden.denz.domain.recovery

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class RecoveryExecutionCheckTest {
    private val zone = ZoneId.of("Europe/Copenhagen")
    private val now = Instant.parse("2026-12-22T19:00:00Z")
    private val inputs =
        RecoveryInputs.create(
            muscles = listOf(RecoveryMuscle(CHEST, "Chest", 48)),
            exerciseTags = mapOf("press" to listOf(CHEST)),
        )

    @Test
    fun startingTooEarlyWarnsAboutTheNearestPerformedSessionUsingRealTimes() {
        val candidate =
            RecoveryCandidate(null, "Strength", Moment.at(Instant.parse("2026-12-22T09:00:00Z"), zone), listOf("press"))
        val performed =
            performed("log-yesterday", "Chest", "Run plan", "running", "2026-12-21T17:00:00Z")

        val warning =
            RecoveryExecutionCheck
                .check(
                    candidate,
                    listOf(performed),
                    emptyList(),
                    inputs,
                    crossProgram = false,
                ).single()

        assertThat(warning.direction).isEqualTo(RecoveryWarningDirection.BEFORE)
        assertThat(warning.elapsed).isEqualTo(Duration.ofHours(16))
        assertThat(warning.required).isEqualTo(Duration.ofHours(48))
        assertThat((warning.otherRef as RecoverySessionReference.Performed).sessionName).isEqualTo("Chest")
        assertThat(warning.otherRef.programName).isEqualTo("Run plan")
    }

    @Test
    fun dateOnlyCandidateUsesWholeCalendarDaysAgainstPerformedActualMoments() {
        val candidate =
            RecoveryCandidate("push", "Strength", Moment.dateOnly(LocalDate.of(2026, 12, 22)), listOf("press"))
        val performed = performed("log-yesterday", "Chest", "Run plan", "running", "2026-12-21T17:00:00Z")

        val warning =
            RecoveryExecutionCheck
                .check(
                    candidate,
                    listOf(performed),
                    emptyList(),
                    inputs,
                    crossProgram = false,
                ).single()

        assertThat(warning.direction).isEqualTo(RecoveryWarningDirection.BEFORE)
        assertThat(warning.elapsed).isEqualTo(Duration.ofHours(24))
        assertThat(warning.required).isEqualTo(Duration.ofHours(48))
    }

    @Test
    fun dateOnlyCandidateTreatsTimedPlanOnTheSameDateAsTheSameMoment() {
        val candidate =
            RecoveryCandidate("push", "Strength", Moment.dateOnly(LocalDate.of(2026, 12, 22)), listOf("press"))
        val planned =
            planned(
                "Strength",
                "Strength",
                "same-day",
                "Chest",
                Moment.at(LocalDate.of(2026, 12, 22), LocalTime.of(20, 0), zone),
            )

        val warnings =
            RecoveryExecutionCheck.check(
                candidate,
                emptyList(),
                listOf(planned),
                inputs,
                crossProgram = false,
            )

        assertThat(warnings.map { it.direction }).containsExactly(RecoveryWarningDirection.BEFORE)
        assertThat(warnings.single().elapsed).isEqualTo(Duration.ZERO)
    }

    @Test
    fun dateOnlyCandidateWarnsAboutSameDayPerformedSessionAtZeroHours() {
        val candidate =
            RecoveryCandidate("push", "Strength", Moment.dateOnly(LocalDate.of(2026, 12, 22)), listOf("press"))
        val performed = performed("log-today", "Chest", "Strength", "strength", "2026-12-22T10:00:00Z")

        val warning =
            RecoveryExecutionCheck
                .check(candidate, listOf(performed), emptyList(), inputs, crossProgram = false)
                .single()

        assertThat(warning.direction).isEqualTo(RecoveryWarningDirection.BEFORE)
        assertThat(warning.elapsed).isEqualTo(Duration.ZERO)
        assertThat(warning.required).isEqualTo(Duration.ofHours(48))
        assertThat(warning.otherRef.id).isEqualTo("log-today")
    }

    @Test
    fun refuseModeStillReturnsOnlyAWarningWhenTheCandidateIsPushedTooSoon() {
        val candidate = RecoveryCandidate("push", "Strength", Moment.at(now, zone), listOf("press"))
        val performed =
            performed("log-yesterday", "Chest", "Strength", "strength", "2026-12-21T19:00:00Z")

        val warnings =
            RecoveryExecutionCheck.check(
                candidate,
                listOf(performed),
                emptyList(),
                inputs.copy(mode = RecoveryMode.REFUSE),
                crossProgram = false,
            )

        assertThat(warnings.map { it.direction }).containsExactly(RecoveryWarningDirection.BEFORE)
        assertThat(warnings.single().elapsed).isEqualTo(Duration.ofHours(24))
    }

    @Test
    fun aPlannedTimedSessionTomorrowCanBeTooSoonForAQuickWorkout() {
        val candidate = RecoveryCandidate(null, null, Moment.at(now, zone), listOf("press"))
        val planned =
            planned(
                "Strength",
                "Strength",
                "tomorrow",
                "Chest",
                Moment.at(LocalDate.of(2026, 12, 23), LocalTime.of(8, 0), zone),
            )

        val warning =
            RecoveryExecutionCheck
                .check(
                    candidate,
                    emptyList(),
                    listOf(planned),
                    inputs.copy(crossProgramRecovery = true),
                    crossProgram = true,
                ).single()

        assertThat(warning.direction).isEqualTo(RecoveryWarningDirection.AFTER)
        assertThat(warning.elapsed).isEqualTo(Duration.ofHours(12))
        assertThat(warning.required).isEqualTo(Duration.ofHours(48))
        assertThat((warning.otherRef as RecoverySessionReference.Planned).sessionName).isEqualTo("Chest")
        assertThat(warning.otherRef.moment).isEqualTo(planned.moment)
    }

    @Test
    fun anUntimedPlannedSessionTomorrowCountsAsTwentyFourHoursAway() {
        val candidate = RecoveryCandidate(null, null, Moment.at(now, zone), listOf("press"))
        val planned = planned("strength", "Strength", "tomorrow", "Chest", Moment.dateOnly(LocalDate.of(2026, 12, 23)))

        val warning =
            RecoveryExecutionCheck
                .check(
                    candidate,
                    emptyList(),
                    listOf(planned),
                    inputs.copy(crossProgramRecovery = true),
                    crossProgram = true,
                ).single()

        assertThat(warning.direction).isEqualTo(RecoveryWarningDirection.AFTER)
        assertThat(warning.elapsed).isEqualTo(Duration.ofHours(24))
    }

    @Test
    fun aLaterOccurrenceOfTheCandidatesSessionIsNotTreatedAsTheCandidateProjection() {
        val candidate = RecoveryCandidate("push", "Strength", Moment.at(now, zone), listOf("press"))
        val nextOccurrence =
            planned(
                "Strength",
                "Strength",
                "push",
                "Chest",
                Moment.at(now.plusSeconds(12 * 3_600), zone),
            )

        val warning =
            RecoveryExecutionCheck
                .check(
                    candidate,
                    emptyList(),
                    listOf(nextOccurrence),
                    inputs,
                    crossProgram = false,
                ).single()

        assertThat(warning.direction).isEqualTo(RecoveryWarningDirection.AFTER)
        assertThat(warning.otherRef.id).isEqualTo("push")
        assertThat(warning.otherRef.moment).isEqualTo(nextOccurrence.moment)
        assertThat(warning.elapsed).isEqualTo(Duration.ofHours(12))
    }

    @Test
    fun warningsUseTheNearestEarlierAndLaterSessionsForEachMuscle() {
        val candidate = RecoveryCandidate("push", "Strength", Moment.at(now, zone), listOf("press"))
        val performed = performed("far-log", "Far", "Run plan", "running", "2026-12-20T19:00:00Z")
        val earlierPlan =
            planned("Strength", "Strength", "earlier", "Earlier", Moment.at(now.minusSeconds(12 * 3_600), zone))
        val nearestLater =
            planned("Strength", "Strength", "next", "Next", Moment.at(now.plusSeconds(20 * 3_600), zone))
        val fartherLater =
            planned("Strength", "Strength", "farther", "Farther", Moment.at(now.plusSeconds(30 * 3_600), zone))

        val warnings =
            RecoveryExecutionCheck.check(
                candidate,
                listOf(performed),
                listOf(fartherLater, earlierPlan, nearestLater),
                inputs,
                crossProgram = false,
            )

        assertThat(warnings.map { it.direction }).containsExactly(
            RecoveryWarningDirection.BEFORE,
            RecoveryWarningDirection.AFTER,
        )
        assertThat(warnings[0].otherRef.id).isEqualTo("earlier")
        assertThat(warnings[0].elapsed).isEqualTo(Duration.ofHours(12))
        assertThat(warnings[1].otherRef.id).isEqualTo("next")
        assertThat(warnings[1].elapsed).isEqualTo(Duration.ofHours(20))
    }

    @Test
    fun performedSessionsFromOtherProgramsCountEvenWhenCrossProgramRecoveryIsOff() {
        val candidate = RecoveryCandidate(null, "Strength", Moment.at(now, zone), listOf("press"))
        val performed =
            performed("log-run", "Quads", "Run plan", "running", "2026-12-22T09:00:00Z")

        val warning =
            RecoveryExecutionCheck
                .check(candidate, listOf(performed), emptyList(), inputs, crossProgram = false)
                .single()

        assertThat(warning.elapsed).isEqualTo(Duration.ofHours(10))
        assertThat(warning.otherRef.programName).isEqualTo("Run plan")
        assertThat(warning.otherRef.id).isEqualTo("log-run")
    }

    @Test
    fun plannedSessionsFromOtherProgramsAreOnlyIncludedWhenTheSettingAndCallAllowThem() {
        val candidate = RecoveryCandidate("push", "Strength", Moment.at(now, zone), listOf("press"))
        val planned = planned("run", "Run plan", "intervals", "Chest", Moment.at(now.plusSeconds(12 * 3_600), zone))

        assertThat(
            RecoveryExecutionCheck.check(
                candidate,
                emptyList(),
                listOf(planned),
                inputs.copy(crossProgramRecovery = false),
                crossProgram = true,
            ),
        ).isEmpty()
        assertThat(
            RecoveryExecutionCheck.check(
                candidate,
                emptyList(),
                listOf(planned),
                inputs.copy(crossProgramRecovery = true),
                crossProgram = false,
            ),
        ).isEmpty()
    }

    @Test
    fun offReturnsNoWarningsInAnyMode() {
        val candidate = RecoveryCandidate(null, null, Moment.at(now, zone), listOf("press"))
        val performed = performed("log", "Chest", "Strength", "strength", "2026-12-22T09:00:00Z")
        val planned = planned("run", "Run plan", "intervals", "Chest", Moment.dateOnly(LocalDate.of(2026, 12, 23)))

        assertThat(
            RecoveryExecutionCheck.check(
                candidate,
                listOf(performed),
                listOf(planned),
                inputs.copy(mode = RecoveryMode.OFF, crossProgramRecovery = true),
                crossProgram = true,
            ),
        ).isEmpty()
    }

    private fun performed(
        id: String,
        sessionName: String,
        programName: String,
        programId: String,
        at: String,
    ) = PerformedRecoverySession(
        logId = id,
        sessionName = sessionName,
        programId = programId,
        programName = programName,
        moment = Moment.at(Instant.parse(at), zone),
        exerciseIds = listOf("press"),
    )

    private fun planned(
        programId: String,
        programName: String,
        sessionId: String,
        sessionName: String?,
        moment: Moment,
    ) = PlannedRecoverySession(
        programId = programId,
        programName = programName,
        sessionId = sessionId,
        sessionName = sessionName,
        moment = moment,
        muscles = inputs.musclesForExercise("press"),
    )

    private companion object {
        const val CHEST = "chest"
    }
}
