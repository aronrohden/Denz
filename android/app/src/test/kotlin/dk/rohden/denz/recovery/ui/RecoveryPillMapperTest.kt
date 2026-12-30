package dk.rohden.denz.recovery.ui

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.exercise.NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.cutForDisplay
import dk.rohden.denz.domain.program.Block
import dk.rohden.denz.domain.program.Day
import dk.rohden.denz.domain.program.Lifecycle
import dk.rohden.denz.domain.program.Phase
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.PlanExercise
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.Session
import dk.rohden.denz.domain.recovery.ConflictKey
import dk.rohden.denz.domain.recovery.ConflictKind
import dk.rohden.denz.domain.recovery.Moment
import dk.rohden.denz.domain.recovery.RecoveryConflict
import dk.rohden.denz.domain.recovery.RecoveryInputs
import dk.rohden.denz.domain.recovery.RecoveryMuscle
import dk.rohden.denz.domain.recovery.RecoveryReport
import dk.rohden.denz.domain.recovery.RecoverySessionReference
import dk.rohden.denz.domain.recovery.RecoveryWarning
import dk.rohden.denz.domain.recovery.RecoveryWarningDirection
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.ProjectionEntry
import dk.rohden.denz.domain.schedule.SessionPosition
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.domain.schedule.SlotKey
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.util.Locale

private const val CHEST = "chest"
private const val TRICEPS = "triceps"
private const val SIDE_DELTS = "side-delts"

class RecoveryPillMapperTest {
    private val inputs =
        RecoveryInputs.create(
            muscles =
                listOf(
                    RecoveryMuscle(CHEST, "Chest", 48),
                    RecoveryMuscle(TRICEPS, "Triceps", 36),
                    RecoveryMuscle(SIDE_DELTS, "Side delts", 48),
                ),
            exerciseTags =
                mapOf(
                    "press" to listOf(CHEST),
                    "pushdown" to listOf(TRICEPS),
                    "raise" to listOf(SIDE_DELTS),
                ),
        )
    private val program =
        Program(
            id = "program",
            name = "Strength",
            lifecycle = Lifecycle.Known.DRAFT,
            creditName = null,
            defaultKey = null,
            phases =
                listOf(
                    Phase(
                        "phase",
                        "Upper",
                        PhaseLength.Once,
                        0,
                        listOf(
                            Day(
                                "day-1",
                                false,
                                listOf(
                                    Session("upper", "Upper", null, emptyList()),
                                    Session("earlier-triceps", "Earlier Triceps", null, emptyList()),
                                    Session("earlier-chest", "Earlier Chest", null, emptyList()),
                                ),
                            ),
                            Day(
                                "day-2",
                                false,
                                listOf(
                                    Session(
                                        "push",
                                        "Push",
                                        null,
                                        listOf(
                                            block("press-block", "press"),
                                            block("tri-block", "pushdown"),
                                            block("raise-block", "raise"),
                                        ),
                                    ),
                                ),
                            ),
                        ),
                    ),
                ),
        )

    @Test
    fun executionWarningUsesTheStandardPillModelAndPreservesTheDirection() {
        val date = LocalDate.of(2026, 12, 30)
        val candidate =
            ProjectionEntry.Session(
                programId = "program",
                programName = "Strength",
                date = date,
                occurrence = OccurrenceKey("run", SlotKey("phase", 0, "day"), "push"),
                sessionId = "push",
                name = "Push",
                timeOfDayMinutes = null,
                status = SessionStatus.TODAY,
                position = SessionPosition("Strength", "phase", "Upper", 1, 1, 0, 1, 2),
                planOrder = 0,
            )
        val warning =
            RecoveryWarning(
                muscleId = CHEST,
                otherRef =
                    RecoverySessionReference.Planned(
                        "pull",
                        "Pull",
                        "running",
                        "Running",
                        Moment.dateOnly(date.plusDays(1)),
                    ),
                direction = RecoveryWarningDirection.AFTER,
                elapsed = Duration.ofHours(24),
                required = Duration.ofHours(48),
            )

        val pill = checkNotNull(ExecutionRecoveryPillMapper.map(candidate, listOf(warning), inputs))

        assertThat(pill.muscleName).isEqualTo("Chest")
        assertThat(pill.elapsedHours).isEqualTo(24)
        assertThat(pill.requiredHours).isEqualTo(48)
        assertThat(pill.conflicts.single().otherProgramName).isEqualTo("Running")
        assertThat(pill.conflicts.single().direction).isEqualTo(RecoveryWarningDirection.AFTER)
    }

    @Test
    fun theWorstSessionConflictAndOnlyItsMatchingBlocksAreMapped() {
        val report =
            RecoveryReport(
                listOf(
                    conflict(CHEST, "upper", "push", elapsed = 24 * 60, required = 48 * 60),
                    conflict(TRICEPS, "upper", "push", elapsed = 24 * 60, required = 36 * 60),
                ),
            )

        val presentation = RecoveryPillMapper.map(program, report, inputs, Locale.US)

        assertThat(presentation.sessionPills["push"]?.copy(conflicts = emptyList()))
            .isEqualTo(RecoveryPillModel("Chest", 24, 48, furtherGroups = 1))
        assertThat(presentation.blockPills["press-block"]?.copy(conflicts = emptyList()))
            .isEqualTo(RecoveryPillModel("Chest", 24, 48, furtherGroups = 0))
        assertThat(presentation.blockPills["tri-block"]?.copy(conflicts = emptyList()))
            .isEqualTo(RecoveryPillModel("Triceps", 24, 36, furtherGroups = 0))
        assertThat(presentation.blockPills["raise-block"]).isNull()
        assertThat(
            presentation.sessionPills
                .getValue("push")
                .conflicts
                .map { it.muscleName },
        ).isEqualTo(listOf("Chest", "Triceps"))
        assertThat(presentation.warnings.single().sessionName).isEqualTo("Push")
        assertThat(presentation.warningCount).isEqualTo(1)
    }

    @Test
    fun elapsedHoursRoundDownAndEqualSeverityUsesRegionalNameOrder() {
        val report =
            RecoveryReport(
                listOf(
                    conflict(TRICEPS, "earlier-triceps", "push", elapsed = 24 * 60 - 1, required = 48 * 60),
                    conflict(CHEST, "earlier-chest", "push", elapsed = 24 * 60 - 1, required = 48 * 60),
                ),
            )

        val pill = RecoveryPillMapper.map(program, report, inputs, Locale.US).sessionPills.getValue("push")

        assertThat(pill.copy(conflicts = emptyList())).isEqualTo(RecoveryPillModel("Chest", 23, 48, furtherGroups = 1))
    }

    @Test
    fun anEmptyReportProducesNoPillsOrWarningCount() {
        val presentation = RecoveryPillMapper.map(program, RecoveryReport(), inputs, Locale.US)

        assertThat(presentation.sessionPills).isEmpty()
        assertThat(presentation.blockPills).isEmpty()
        assertThat(presentation.warningCount).isEqualTo(0)
    }

    @Test
    fun warningCountCountsConflictingSessionsNotConflictingMuscleGroups() {
        val twoSessionProgram =
            program.copy(
                phases =
                    listOf(
                        program.phases.single().copy(
                            days =
                                program.phases.single().days +
                                    Day(
                                        "day-3",
                                        false,
                                        listOf(Session("pull", "Pull", null, listOf(block("pull-block", "press")))),
                                    ),
                        ),
                    ),
            )
        val report =
            RecoveryReport(
                listOf(
                    conflict(CHEST, "upper", "push", elapsed = 24 * 60, required = 48 * 60),
                    conflict(TRICEPS, "upper", "push", elapsed = 24 * 60, required = 36 * 60),
                    conflict(CHEST, "push", "pull", elapsed = 24 * 60, required = 48 * 60),
                ),
            )

        assertThat(RecoveryPillMapper.map(twoSessionProgram, report, inputs, Locale.US).warningCount).isEqualTo(2)
    }

    @Test
    fun thePillRetainsEachConflictButCountsEachMuscleOnlyOnce() {
        val report =
            RecoveryReport(
                listOf(
                    conflict(CHEST, "upper", "push", elapsed = 24 * 60, required = 48 * 60),
                    conflict(CHEST, "earlier-chest", "push", elapsed = 12 * 60, required = 48 * 60),
                ),
            )

        val pill = RecoveryPillMapper.map(program, report, inputs, Locale.US).sessionPills.getValue("push")

        assertThat(pill.furtherGroups).isEqualTo(0)
        assertThat(pill.conflicts.map { it.earlierSessionId }).containsExactly("earlier-chest", "upper")
    }

    @Test
    fun mappedNamesAreLimitedForThePillAndEachConflictDetail() {
        val longName = "A".repeat(NAME_MAX_CODE_POINTS + 5)
        val longProgram = "P".repeat(dk.rohden.denz.domain.program.PROGRAM_NAME_MAX_CODE_POINTS + 5)
        val namedProgram =
            program.copy(
                phases =
                    program.phases.map { phase ->
                        phase.copy(
                            name = longName,
                            days =
                                phase.days.map { day ->
                                    day.copy(
                                        sessions = day.sessions.map { session -> session.copy(name = longName) },
                                    )
                                },
                        )
                    },
            )
        val crossProgram =
            conflict(CHEST, "elsewhere", "push", elapsed = 24 * 60, required = 48 * 60).copy(
                key = ConflictKey(CHEST, "elsewhere", "push", ConflictKind.CROSS_PROGRAM),
                otherProgramName = longProgram,
                otherSessionName = longName,
                otherDate = java.time.LocalDate.of(2026, 12, 22),
            )
        val namedInputs =
            inputs.copy(
                muscles =
                    inputs.muscles.map { muscle ->
                        if (muscle.id ==
                            CHEST
                        ) {
                            muscle.copy(name = longName)
                        } else {
                            muscle
                        }
                    },
            )

        val presentation =
            RecoveryPillMapper.map(namedProgram, RecoveryReport(listOf(crossProgram)), namedInputs, Locale.US)
        val detail =
            presentation.sessionPills
                .getValue("push")
                .conflicts
                .single()

        assertThat(detail.muscleName).isEqualTo(longName.cutForDisplay(NAME_MAX_CODE_POINTS))
        assertThat(
            detail.earlierSessionName,
        ).isEqualTo(longName.cutForDisplay(dk.rohden.denz.domain.program.PLAN_NAME_MAX_CODE_POINTS))
        assertThat(
            detail.otherProgramName,
        ).isEqualTo(longProgram.cutForDisplay(dk.rohden.denz.domain.program.PROGRAM_NAME_MAX_CODE_POINTS))
        assertThat(
            detail.otherSessionName,
        ).isEqualTo(longName.cutForDisplay(dk.rohden.denz.domain.program.PLAN_NAME_MAX_CODE_POINTS))
        assertThat(
            detail.laterSessionName,
        ).isEqualTo(longName.cutForDisplay(dk.rohden.denz.domain.program.PLAN_NAME_MAX_CODE_POINTS))
    }

    private fun conflict(
        muscleId: String,
        earlier: String,
        later: String,
        elapsed: Int,
        required: Int,
    ) = RecoveryConflict(
        key = ConflictKey(muscleId, earlier, later, ConflictKind.IN_PHASE),
        muscleId = muscleId,
        earlierSessionId = earlier,
        laterSessionId = later,
        elapsedMinutes = elapsed,
        requiredMinutes = required,
    )

    private fun block(
        id: String,
        exerciseId: String,
    ) = Block(
        id = id,
        exerciseId = exerciseId,
        exercise =
            PlanExercise(
                exerciseId,
                cooldownSeconds = 0.0,
                options = emptyList(),
                trackingType = TrackingType.Known.REPS_WEIGHT,
                name = ExerciseName("", exerciseId, exerciseId),
            ),
        optionId = null,
        effectiveOptionId = null,
        notes = null,
        customised = false,
        sets = emptyList(),
    )
}
