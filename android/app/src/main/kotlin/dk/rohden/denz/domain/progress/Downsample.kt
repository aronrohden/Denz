package dk.rohden.denz.domain.progress

import java.time.LocalDate
import java.time.temporal.IsoFields

private const val MOST_POINTS = 300
private const val MONTHLY_ABOVE = 1500
private const val MONTHS_PER_YEAR = 12

/**
 * Keeps a long history readable and never more than [MOST_POINTS] points: one per week, per month or per some months,
 * that keeps the best value and the records.
 */
object Downsample {
    fun apply(
        points: List<TrendPoint>,
        metric: TrendMetric,
    ): List<TrendPoint> {
        if (points.size <= MOST_POINTS) return points
        val weekly =
            points.takeIf { it.size <= MONTHLY_ABOVE }?.let {
                bucketed(it, metric) { date ->
                    date.get(IsoFields.WEEK_BASED_YEAR) to date.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)
                }
            }
        return weekly?.takeIf { it.size <= MOST_POINTS } ?: byMonths(points, metric)
    }

    private fun byMonths(
        points: List<TrendPoint>,
        metric: TrendMetric,
    ): List<TrendPoint> =
        generateSequence(1) { it + 1 }
            .map { months ->
                bucketed(points, metric) { (it.year * MONTHS_PER_YEAR + it.monthValue - 1).floorDiv(months) }
            }.first { it.size <= MOST_POINTS }

    private fun bucketed(
        points: List<TrendPoint>,
        metric: TrendMetric,
        bucket: (LocalDate) -> Any,
    ): List<TrendPoint> = points.groupBy { bucket(it.date) }.values.flatMap { reduce(it, metric) }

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
