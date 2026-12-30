package dk.rohden.denz.domain.schedule

import assertk.assertThat
import assertk.assertions.containsExactly
import org.junit.Test

private const val DAYS_IN_YEAR_AHEAD = 366
private const val SESSIONS_PER_DAY = 5

class ScheduleProjectorWorstCaseTest {
    @Test
    fun worstCaseProgramsProjectEverySessionOfTheYearAhead() {
        val entries = (1..3).map { worstCaseScheduleFixture(it).project().entries.size }

        val everySession = DAYS_IN_YEAR_AHEAD * SESSIONS_PER_DAY
        assertThat(entries).containsExactly(everySession, everySession, everySession)
    }
}
