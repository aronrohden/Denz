package dk.rohden.denz.domain.progress

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate

private val SUNDAY = LocalDate.of(2027, 1, 10)
private val SATURDAY = SUNDAY.minusDays(1)
private val MONDAY = LocalDate.of(2027, 1, 4)

class PeriodsTest {
    private fun workout(
        startedAt: String,
        zone: String,
    ) = WorkoutAggregate.of("id", Instant.parse(startedAt), zone, emptyList())

    @Test
    fun aDanishWeekStartsOnMondaySoThatMondayAndSundayBothCount() {
        val week = WeekWindow.of(SUNDAY, DayOfWeek.MONDAY)

        assertThat(week.start).isEqualTo(MONDAY)
        assertThat(MONDAY in week).isTrue()
        assertThat(SUNDAY in week).isTrue()
        assertThat(MONDAY.minusDays(1) in week).isFalse()
        assertThat(SUNDAY.plusDays(1) in week).isFalse()
    }

    @Test
    fun aUsWeekStartsOnSundaySoThatYesterdaySaturdayDoesNotCount() {
        val week = WeekWindow.of(SUNDAY, DayOfWeek.SUNDAY)

        assertThat(week.start).isEqualTo(SUNDAY)
        assertThat(SATURDAY in week).isFalse()
    }

    @Test
    fun theWorkoutsDateIsTheOneInTheZoneItWasLoggedIn() {
        val lateSaturdayInNewYork = workout("2027-01-10T04:30:00Z", "America/New_York")
        val sundayInCopenhagen = workout("2027-01-10T04:30:00Z", "Europe/Copenhagen")

        assertThat(lateSaturdayInNewYork.localDate).isEqualTo(SATURDAY)
        assertThat(sundayInCopenhagen.localDate).isEqualTo(SUNDAY)
        assertThat(workout("2027-01-10T23:30:00Z", "Not/AZone").localDate).isEqualTo(SUNDAY)
    }

    @Test
    fun aWeekWithAClockChangeHasSevenDatesAndKeepsItsLateSundayWorkout() {
        // Clocks go forward in Copenhagen on 28 March 2027.
        val week = WeekWindow.of(LocalDate.of(2027, 3, 28), DayOfWeek.MONDAY)

        assertThat(week.start).isEqualTo(LocalDate.of(2027, 3, 22))
        assertThat(week.end).isEqualTo(LocalDate.of(2027, 3, 29))
        assertThat(workout("2027-03-28T21:30:00Z", "Europe/Copenhagen").localDate in week).isTrue()
        assertThat(workout("2027-03-28T22:30:00Z", "Europe/Copenhagen").localDate in week).isFalse()
    }

    @Test
    fun periodsCoverTheWeekTheCalendarMonthAndAllTime() {
        val week = PeriodWindow.week(SUNDAY, DayOfWeek.MONDAY)
        val month = PeriodWindow.month(SUNDAY)

        assertThat(week).isEqualTo(PeriodWindow(MONDAY, LocalDate.of(2027, 1, 11)))
        assertThat(month).isEqualTo(PeriodWindow(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 2, 1)))
        assertThat(LocalDate.of(2026, 12, 31) in month).isFalse()
        assertThat(LocalDate.of(1990, 1, 1) in PeriodWindow.all).isTrue()
    }
}
