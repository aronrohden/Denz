package dk.rohden.denz.programs.ui

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import dk.rohden.denz.domain.program.BlockRow
import dk.rohden.denz.domain.program.DayRow
import dk.rohden.denz.domain.program.PhaseRow
import dk.rohden.denz.domain.program.PlanRows
import dk.rohden.denz.domain.program.PlanTreeBuilder
import dk.rohden.denz.domain.program.ProgramRow
import dk.rohden.denz.domain.program.SessionRow
import dk.rohden.denz.domain.program.SetRow
import dk.rohden.denz.recovery.ui.RecoveryPresentation
import org.junit.Test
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
}
