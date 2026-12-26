package dk.rohden.denz.exercises.ui

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import dk.rohden.denz.testing.generatedLibrary
import org.junit.Test
import kotlin.time.measureTime

private const val ROWS = 1_000
private const val RUNS = 21

// One frame at 60 Hz. Filtering takes well under 1 ms (design D10); the median leaves out pauses of the test machine.
private const val BOUND_MILLIS = 16L

class ExerciseFilterTimingTest {
    @Test
    fun aThousandRowsAreFilteredWithinAFrame() {
        val index = indexLibrary(generatedLibrary(ROWS))
        val filters = ExerciseFilters(muscleIds = setOf("chest"), equipmentIds = setOf("barbell"))
        assertThat(index.matching("movement 0999 barbell", filters).rows.size).isEqualTo(1)

        val times =
            (0 until RUNS).map { run ->
                measureTime { index.matching("mov other $run", filters) }.inWholeMilliseconds
            }

        assertThat(times.sorted()[RUNS / 2]).isLessThan(BOUND_MILLIS)
    }
}
