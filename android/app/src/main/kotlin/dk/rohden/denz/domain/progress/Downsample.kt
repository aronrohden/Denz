package dk.rohden.denz.domain.progress

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.IsoFields

private const val WEEKLY_ABOVE = 300
private const val MONTHLY_ABOVE = 1500

/** Keeps a long history readable: one point per week, or per month, that keeps the best value and the records. */
object Downsample {
    fun apply(
        points: List<TrendPoint>,
        metric: TrendMetric,
    ): List<TrendPoint> {
        if (points.size <= WEEKLY_ABOVE) return points
        val bucket: (LocalDate) -> Any =
            if (points.size > MONTHLY_ABOVE) {
                { YearMonth.from(it) }
            } else {
                { it.get(IsoFields.WEEK_BASED_YEAR) to it.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR) }
            }
        return points.groupBy { bucket(it.date) }.values.flatMap { reduce(it, metric) }
    }

    private fun reduce(
        points: List<TrendPoint>,
        metric: TrendMetric,
    ): List<TrendPoint> {
        if (metric.isTotal) return listOf(points.last().copy(value = points.sumOf { it.value }))
        val order = compareBy<TrendPoint> { if (metric.lowerIsBetter) -it.value else it.value }
        val best = points.maxWith(order)
        val record = points.filter { it.isRecord }.maxWithOrNull(order)
        return if (record == null || best.isRecord) listOf(best) else listOf(best, record).sortedBy { it.startedAt }
    }
}
