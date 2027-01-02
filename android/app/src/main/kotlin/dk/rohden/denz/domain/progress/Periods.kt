package dk.rohden.denz.domain.progress

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

private const val DAYS_PER_WEEK = 7L

/** The seven dates of a week that starts on the region's first day of week. */
data class WeekWindow(
    val start: LocalDate,
) {
    val end: LocalDate get() = start.plusDays(DAYS_PER_WEEK)

    operator fun contains(date: LocalDate): Boolean = date >= start && date < end

    companion object {
        fun of(
            today: LocalDate,
            firstDayOfWeek: DayOfWeek,
        ) = WeekWindow(today.with(TemporalAdjusters.previousOrSame(firstDayOfWeek)))
    }
}

/** Dates from [start] up to, but not including, [end]. A missing bound is open. */
data class PeriodWindow(
    val start: LocalDate?,
    val end: LocalDate?,
) {
    operator fun contains(date: LocalDate): Boolean = (start == null || date >= start) && (end == null || date < end)

    companion object {
        val all = PeriodWindow(null, null)

        fun week(
            today: LocalDate,
            firstDayOfWeek: DayOfWeek,
        ): PeriodWindow = WeekWindow.of(today, firstDayOfWeek).let { PeriodWindow(it.start, it.end) }

        fun month(today: LocalDate): PeriodWindow {
            val first = today.withDayOfMonth(1)
            return PeriodWindow(first, first.plusMonths(1))
        }
    }
}
