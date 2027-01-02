package dk.rohden.denz.domain.progress

import java.time.LocalDate

private const val QUARTER = 3L
private const val HALF_YEAR = 6L
private const val YEAR = 12L

/** How far back a trend looks. */
enum class TrendRange(
    private val months: Long?,
) {
    ONE_MONTH(1),
    THREE_MONTHS(QUARTER),
    SIX_MONTHS(HALF_YEAR),
    ONE_YEAR(YEAR),
    ALL(null),
    ;

    /** The first date in the range that ends [today], or null where it has no start. */
    fun start(today: LocalDate): LocalDate? = months?.let(today::minusMonths)

    companion object {
        val DEFAULT = SIX_MONTHS
    }
}

object RangeFilter {
    // No upper bound: a workout logged in a zone ahead of this one can be dated tomorrow.
    fun apply(
        points: List<TrendPoint>,
        range: TrendRange,
        today: LocalDate,
    ): List<TrendPoint> {
        val start = range.start(today) ?: return points
        return points.filter { it.date >= start }
    }
}
