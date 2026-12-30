package dk.rohden.denz.calendar.ui

import assertk.assertThat
import assertk.assertions.hasSize
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThanOrEqualTo
import dk.rohden.denz.data.schedule.ScheduleSnapshot
import dk.rohden.denz.domain.schedule.PERFORMANCE_DECISION_COUNT
import dk.rohden.denz.domain.schedule.PERFORMANCE_PERFORMED_COUNT
import dk.rohden.denz.domain.schedule.PERFORMANCE_TODAY
import dk.rohden.denz.domain.schedule.PERFORMANCE_ZONE
import dk.rohden.denz.domain.schedule.worstCaseScheduleFixture
import org.junit.Test
import java.time.DayOfWeek
import java.time.YearMonth
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.measureTime
import dk.rohden.denz.data.schedule.ScheduleDay as SnapshotDay

private const val TIMING_RUNS = 21
private const val WARM_UP_RUNS = 20
private val CALENDAR_MAPPING_BOUND = 30.milliseconds

class CalendarMappingTimingTest {
    private val fixtures = (1..3).map(::worstCaseScheduleFixture)
    private val snapshot =
        ScheduleSnapshot(
            today = SnapshotDay(PERFORMANCE_TODAY, PERFORMANCE_ZONE),
            projections = fixtures.map { it.project() },
            performed = fixtures.flatMap { it.performed },
        )

    @Test
    fun visibleMonthAndItsNeighboursMapWithinTheirBound() {
        var mappedState = CalendarUiState()
        val elapsed =
            medianTime {
                mappedState =
                    snapshot.toCalendarUiState(
                        firstDayOfWeek = DayOfWeek.MONDAY,
                        monthModelCache = CalendarMonthModelCache(),
                    )
            }

        val visibleMonth = YearMonth.from(PERFORMANCE_TODAY)
        println(
            "Calendar mapping for $visibleMonth with three year-ahead schedules, " +
                "$PERFORMANCE_DECISION_COUNT decisions and " +
                "$PERFORMANCE_PERFORMED_COUNT performed per program: $elapsed",
        )
        assertThat(mappedState.monthModels.map(CalendarMonthModel::month))
            .isEqualTo(listOf(visibleMonth.minusMonths(1), visibleMonth, visibleMonth.plusMonths(1)))
        assertThat(mappedState.monthModels.single { it.month == visibleMonth }.days).hasSize(42)
        assertThat(
            mappedState.monthModels
                .single { it.month == visibleMonth }
                .days
                .first { it.isToday }
                .programs,
        ).hasSize(3)
        assertThat(elapsed).isLessThanOrEqualTo(CALENDAR_MAPPING_BOUND)
    }

    /** Warmed up first, so that the median times compiled code and not the loading of classes. */
    private fun medianTime(block: () -> Unit): Duration {
        repeat(WARM_UP_RUNS) { block() }
        return List(TIMING_RUNS) { measureTime(block) }.sorted()[TIMING_RUNS / 2]
    }
}
