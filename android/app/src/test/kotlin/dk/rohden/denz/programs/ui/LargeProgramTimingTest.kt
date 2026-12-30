package dk.rohden.denz.programs.ui

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import dk.rohden.denz.domain.program.PlanRows
import dk.rohden.denz.domain.program.PlanTreeBuilder
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.measureTime

private const val RUNS = 21

// Design Performance. The median leaves out pauses of the machine and the runs before the code is compiled.
private val BUILD_BOUND = 20.milliseconds
private val MAPPING_BOUND = 20.milliseconds

class LargeProgramTimingTest {
    private val rows: PlanRows = largeProgramRows()

    private fun median(block: () -> Unit): Duration = List(RUNS) { measureTime(block) }.sorted()[RUNS / 2]

    @Test
    fun theTreeOfALargeProgramIsBuiltWithinItsBound() {
        val time = median { PlanTreeBuilder.build(rows) }

        println("Tree of ${rows.sets.size} sets: $time")
        assertThat(time).isLessThan(BUILD_BOUND)
    }

    @Test
    fun theRowsOfALargeProgramAreMappedWithinTheirBound() {
        val mapping = programMapping(rows)
        var items = 0

        val time = median { items = mapping() }

        println("Mapping of $items items: $time")
        // A header, seven days and the row that adds one, for each phase.
        assertThat(items).isEqualTo(27)
        assertThat(time).isLessThan(MAPPING_BOUND)
    }

    @Test
    fun theIncrementalRefuseGateForATypicalProgramFitsWithinOneFrame() {
        val refuse = typicalProgramRefusal()

        fun refusal(promptId: Long) = runBlocking { refuse(promptId) }

        val initial = refusal(1)
        assertThat(initial != null).isEqualTo(true)

        val time = median { refusal(2) }

        println("Refuse gate on typical program (refusal=${checkNotNull(initial).conflict.muscleName}): $time")
        assertThat(time).isLessThan(16.milliseconds)
    }
}
