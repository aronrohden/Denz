package dk.rohden.denz.domain.progress

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThanOrEqualTo
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.random.Random

private const val HISTORIES = 100

class DownsampleTest {
    private val start = LocalDate.parse("2017-01-02")

    /** Points [gap] days apart, marked where they beat all before them. */
    private fun history(
        size: Int,
        seed: Int,
        metric: TrendMetric,
        gap: Long = 1,
    ): List<TrendPoint> {
        val random = Random(seed)
        var best: Double? = null
        return (0 until size).map { index ->
            val value = random.nextInt(1, 10_000).toDouble()
            val record = best?.let { if (metric.lowerIsBetter) value < it else value > it } ?: false
            if (best == null || record) best = value
            TrendPoint("$index", Instant.EPOCH.plusSeconds(index.toLong()), start.plusDays(index * gap), value, record)
        }
    }

    @Test
    fun aTypicalRangeIsLeftAsItIs() {
        val points = history(300, 1, TrendMetric.TOP_SET)

        assertThat(Downsample.apply(points, TrendMetric.TOP_SET)).isEqualTo(points)
    }

    @Test
    fun moreThanThreeHundredPointsBecomeOnePerWeekAndMoreThanFifteenHundredOnePerMonth() {
        val weekly = Downsample.apply(history(350, 1, TrendMetric.VOLUME), TrendMetric.VOLUME)
        val monthly = Downsample.apply(history(1600, 1, TrendMetric.VOLUME), TrendMetric.VOLUME)

        assertThat(weekly.size).isEqualTo(50)
        // January 2017 to May 2021.
        assertThat(monthly.size).isEqualTo(53)
    }

    @Test
    fun theBestAndTheRecordPointsAreKeptExactly() {
        repeat(HISTORIES) { seed ->
            listOf(TrendMetric.TOP_SET, TrendMetric.FASTEST_PACE, TrendMetric.LEAST_ASSISTANCE).forEach { metric ->
                val points = history(400 + seed * 20, seed, metric)
                val reduced = Downsample.apply(points, metric)
                val values = reduced.map { it.value }

                if (metric.lowerIsBetter) {
                    assertThat(values.min(), name = "seed $seed").isEqualTo(points.minOf { it.value })
                } else {
                    assertThat(values.max(), name = "seed $seed").isEqualTo(points.maxOf { it.value })
                }
                assertThat(reduced.size, name = "seed $seed").isLessThanOrEqualTo(points.size / 3)
                // The last record of a week or month is its best one and stands for it.
                val bucket: (TrendPoint) -> Any =
                    if (points.size > 1500) {
                        { YearMonth.from(it.date) }
                    } else {
                        { ChronoUnit.WEEKS.between(start, it.date) }
                    }
                val lastRecords =
                    points
                        .filter { it.isRecord }
                        .groupBy(bucket)
                        .values
                        .map { it.last().workoutId }
                assertThat(reduced.filter { it.isRecord }.map { it.workoutId }, name = "seed $seed")
                    .containsExactly(*lastRecords.toTypedArray())
            }
        }
    }

    @Test
    fun aRecordBesideABetterUnmarkedValueIsStillKept() {
        val points =
            (0 until 350)
                .map {
                    TrendPoint("$it", Instant.EPOCH.plusSeconds(it.toLong()), start.plusDays(it.toLong()), 100.0)
                }.toMutableList()
        // The first value ever is never marked, and here it is above a later record of the same week.
        points[0] = points[0].copy(value = 200.0)
        points[1] = points[1].copy(value = 150.0, isRecord = true)

        val reduced = Downsample.apply(points, TrendMetric.TOP_SET)

        assertThat(reduced.take(2).map { it.value to it.isRecord })
            .isEqualTo(listOf(200.0 to false, 150.0 to true))
    }

    @Test
    fun tenYearsOfTrainingThreeTimesAWeekAreDrawnWithAtMostThreeHundredPoints() {
        TrendMetric.entries.forEach { metric ->
            val points = history(1_560, 5, metric, gap = 2)

            assertThat(Downsample.apply(points, metric).size, name = "$metric").isLessThanOrEqualTo(300)
        }
    }

    @Test
    fun tenYearsTwiceAWeekAndAnyLongerHistoryStayWithinThreeHundredPoints() {
        // 1,040 points would be 520 weeks; 12,000 points three days apart are a century of months.
        listOf(history(1_040, 5, TrendMetric.TOP_SET, gap = 4), history(12_000, 5, TrendMetric.TOP_SET, gap = 3))
            .forEach { points ->
                val marked = points.map { it.copy(isRecord = true) }
                listOf(points, marked).forEach {
                    val reduced = Downsample.apply(it, TrendMetric.TOP_SET)

                    assertThat(reduced.size).isLessThanOrEqualTo(300)
                    assertThat(reduced.maxOf { point -> point.value }).isEqualTo(it.maxOf { point -> point.value })
                    assertThat(reduced.any { point -> point.isRecord }).isEqualTo(true)
                }
            }
    }

    @Test
    fun totalsAreSummed() {
        val points = history(700, 3, TrendMetric.VOLUME)

        val reduced = Downsample.apply(points, TrendMetric.VOLUME)

        assertThat(reduced.sumOf { it.value }).isEqualTo(points.sumOf { it.value })
    }
}
