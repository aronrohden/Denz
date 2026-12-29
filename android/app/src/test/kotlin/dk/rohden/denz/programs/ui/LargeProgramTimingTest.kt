package dk.rohden.denz.programs.ui

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.program.BlockRow
import dk.rohden.denz.domain.program.DayRow
import dk.rohden.denz.domain.program.PhaseRow
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.PlanExercise
import dk.rohden.denz.domain.program.PlanRows
import dk.rohden.denz.domain.program.PlanTreeBuilder
import dk.rohden.denz.domain.program.ProgramRow
import dk.rohden.denz.domain.program.SessionRow
import dk.rohden.denz.domain.program.SetRow
import dk.rohden.denz.domain.program.mapSessions
import dk.rohden.denz.domain.recovery.RecoveryInputs
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.domain.recovery.RecoveryMuscle
import dk.rohden.denz.recovery.ui.RecoveryPresentation
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.util.Locale
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.measureTime

private const val RUNS = 21

// Design Performance. The median leaves out pauses of the machine and the runs before the code is compiled.
private val BUILD_BOUND = 20.milliseconds
private val MAPPING_BOUND = 20.milliseconds

/** The reference large program: 3 phases of 7 days with 3 sessions of 10 blocks of 6 sets. */
class LargeProgramTimingTest {
    private val rows: PlanRows = largeRows()

    private fun median(block: () -> Unit): Duration = List(RUNS) { measureTime(block) }.sorted()[RUNS / 2]

    @Test
    fun theTreeOfALargeProgramIsBuiltWithinItsBound() {
        val time = median { PlanTreeBuilder.build(rows) }

        println("Tree of ${rows.sets.size} sets: $time")
        assertThat(time).isLessThan(BUILD_BOUND)
    }

    @Test
    fun theRowsOfALargeProgramAreMappedWithinTheirBound() {
        val program = checkNotNull(PlanTreeBuilder.build(rows))
        val state = PlanState(loaded = true, overlay = PlanOverlay(stored = program))
        val view = PhaseView(open = program.phases.map { it.id }.toSet())
        var items = 0

        val time =
            median {
                items =
                    programUiState(
                        state,
                        NameField(),
                        NameField(),
                        view,
                        EditorUiContext(SessionSheets(), RecoveryPresentation()),
                    ) { _, _ -> SessionTexts() }.items.size
            }

        println("Mapping of $items items: $time")
        // A header, seven days and the row that adds one, for each phase.
        assertThat(items).isEqualTo(27)
        assertThat(time).isLessThan(MAPPING_BOUND)
    }

    @Test
    fun theIncrementalRefuseGateForATypicalProgramFitsWithinOneFrame() {
        val exercise =
            PlanExercise(
                "exercise",
                cooldownSeconds = 90.0,
                options = emptyList(),
                trackingType = TrackingType.Known.REPS_WEIGHT,
                name = ExerciseName("", "Exercise", "Exercise"),
            )
        val before =
            checkNotNull(PlanTreeBuilder.build(typicalRows())).mapSessions { session ->
                session.copy(blocks = session.blocks.map { it.copy(exercise = exercise) })
            }
        val inputs =
            RecoveryInputs.create(
                muscles = listOf(RecoveryMuscle("chest", "Chest", 48)),
                exerciseTags = mapOf("exercise" to listOf("chest")),
                mode = RecoveryMode.REFUSE,
            )
        val firstDay =
            before.phases
                .first()
                .days
                .first()
        val reordered = firstDay.sessions.map { it.id }.reversed()
        val edit = PlanEdit.Reorder(firstDay.id, reordered)
        val evaluator = RecoveryEvaluator()
        val gate = RecoveryRefusalGate(evaluator, { flowOf(inputs) }, { Locale.US })
        val initial = runBlocking { gate.refusalFor(before, edit, promptId = 1) }
        assertThat(initial != null).isEqualTo(true)

        val time = median { runBlocking { gate.refusalFor(before, edit, promptId = 2) } }

        println("Refuse gate on typical program (refusal=${checkNotNull(initial).conflict.muscleName}): $time")
        assertThat(time).isLessThan(16.milliseconds)
    }

    private fun largeRows(): PlanRows {
        val phases = List(3) { PhaseRow("p$it", it, null, "once", null, 0) }
        val days = phases.flatMap { phase -> List(7) { DayRow("${phase.id}d$it", phase.id, it, rest = false) } }
        val sessions = days.flatMap { day -> List(3) { SessionRow("${day.id}s$it", day.id, it, null, null) } }
        val blocks =
            sessions.flatMap { session ->
                List(10) { BlockRow("${session.id}b$it", session.id, it, "exercise", null, null, false) }
            }
        val sets =
            blocks.flatMap { block ->
                List(6) { SetRow("${block.id}x$it", block.id, it, "working", 8, 60.0, null, null, null) }
            }
        val random = Random(1)
        return PlanRows(
            program = ProgramRow("p", "Large", "draft", null, null),
            phases = phases,
            days = days.shuffled(random),
            sessions = sessions.shuffled(random),
            blocks = blocks.shuffled(random),
            sets = sets.shuffled(random),
        )
    }

    private fun typicalRows(): PlanRows {
        val phases = List(3) { PhaseRow("p$it", it, null, "once", null, 0) }
        val days = phases.flatMap { phase -> List(7) { DayRow("${phase.id}d$it", phase.id, it, rest = false) } }
        val sessions = days.flatMap { day -> List(2) { SessionRow("${day.id}s$it", day.id, it, null, null) } }
        val blocks =
            sessions.flatMap { session ->
                List(8) { BlockRow("${session.id}b$it", session.id, it, "exercise", null, null, false) }
            }
        val sets = blocks.map { block -> SetRow("${block.id}x0", block.id, 0, "working", 8, 60.0, null, null, null) }
        return PlanRows(
            program = ProgramRow("p", "Typical", "draft", null, null),
            phases = phases,
            days = days,
            sessions = sessions,
            blocks = blocks,
            sets = sets,
        )
    }
}
