package dk.rohden.denz.domain.schedule

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThanOrEqualTo
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.measureTime

private const val TIMING_RUNS = 21
private const val DAYS_IN_YEAR_AHEAD = 366
private const val SESSIONS_PER_DAY = 5

private val ONE_PROGRAM_BOUND = 30.milliseconds
private val THREE_PROGRAM_BOUND = 100.milliseconds

class ScheduleProjectorTimingTest {
    @Test
    fun oneWorstCaseProgramProjectsAYearAheadWithinItsBound() {
        val fixture = worstCaseScheduleFixture(programNumber = 1)
        var projectedEntries = 0

        val elapsed = medianTime { projectedEntries = fixture.project().entries.size }

        println(
            "One program, one year, $PERFORMANCE_DECISION_COUNT decisions, " +
                "$PERFORMANCE_PERFORMED_COUNT performed: $elapsed",
        )
        assertThat(projectedEntries).isEqualTo(DAYS_IN_YEAR_AHEAD * SESSIONS_PER_DAY)
        assertThat(elapsed).isLessThanOrEqualTo(ONE_PROGRAM_BOUND)
    }

    @Test
    fun threeWorstCaseProgramsProjectAYearAheadWithinTheirBound() {
        val fixtures = (1..3).map(::worstCaseScheduleFixture)
        var projectedEntries = 0

        val elapsed = medianTime { projectedEntries = fixtures.sumOf { it.project().entries.size } }

        println(
            "Three programs, one year each, $PERFORMANCE_DECISION_COUNT decisions and " +
                "$PERFORMANCE_PERFORMED_COUNT performed per program: $elapsed",
        )
        assertThat(projectedEntries).isEqualTo(3 * DAYS_IN_YEAR_AHEAD * SESSIONS_PER_DAY)
        assertThat(elapsed).isLessThanOrEqualTo(THREE_PROGRAM_BOUND)
    }

    private fun medianTime(block: () -> Unit): Duration =
        List(TIMING_RUNS) { measureTime(block) }.sorted()[TIMING_RUNS / 2]
}
