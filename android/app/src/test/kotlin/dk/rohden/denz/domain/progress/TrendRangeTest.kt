package dk.rohden.denz.domain.progress

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isCloseTo
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.domain.records.RecordType
import dk.rohden.denz.domain.records.RecordValue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class TrendRangeTest {
    private val today = LocalDate.parse("2027-01-02")

    private fun point(
        monthsAgo: Long,
        value: Double = 100.0,
    ) = TrendPoint("w$monthsAgo", Instant.EPOCH, today.minusMonths(monthsAgo), value)

    private val history = listOf(point(30, 80.0), point(12, 90.0), point(6, 95.0), point(3), point(1), point(0, 105.0))

    private fun ages(range: TrendRange) = RangeFilter.apply(history, range, today).map { it.workoutId }

    @Test
    fun theRangesEndTodayAndSixMonthsIsTheFirstChoice() {
        assertThat(TrendRange.DEFAULT).isEqualTo(TrendRange.SIX_MONTHS)
        assertThat(ages(TrendRange.ONE_MONTH)).containsExactly("w1", "w0")
        assertThat(ages(TrendRange.THREE_MONTHS)).containsExactly("w3", "w1", "w0")
        assertThat(ages(TrendRange.SIX_MONTHS)).containsExactly("w6", "w3", "w1", "w0")
        assertThat(ages(TrendRange.ONE_YEAR)).containsExactly("w12", "w6", "w3", "w1", "w0")
        assertThat(ages(TrendRange.ALL)).containsExactly("w30", "w12", "w6", "w3", "w1", "w0")
    }

    @Test
    fun aLongerRangeChangesTheSummarysChange() {
        val timeline = timelineOf(emptyList())

        fun change(range: TrendRange) =
            TrendSummary.of(RangeFilter.apply(history, range, today), TrendMetric.TOP_SET, timeline).change

        assertThat(change(TrendRange.SIX_MONTHS)).isEqualTo(10.0)
        assertThat(change(TrendRange.ONE_YEAR)).isEqualTo(15.0)
    }

    @Test
    fun aRangeAfterTheLastWorkoutIsEmpty() {
        assertThat(RangeFilter.apply(listOf(point(8)), TrendRange.SIX_MONTHS, today)).isEmpty()
        assertThat(RangeFilter.apply(listOf(point(8)), TrendRange.ALL, today)).containsExactly(point(8))
    }

    @Test
    fun onePointHasALatestValueButNoChange() {
        val summary = TrendSummary.of(listOf(point(0, 105.0)), TrendMetric.TOP_SET, timelineOf(emptyList()))

        assertThat(summary.count).isEqualTo(1)
        assertThat(summary.latest).isEqualTo(105.0)
        assertThat(summary.change).isNull()
    }

    @Test
    fun theSummaryHoldsTheExtremesTheRecordsAndTheCurrentRecord() {
        val sets = listOf(pressSet(0, 5, 100.0), pressSet(1, 5, 110.0), pressSet(2, 5, 90.0))
        val timeline = timelineOf(sets)

        val summary = TrendSummary.of(points(TrendMetric.TOP_SET, sets), TrendMetric.TOP_SET, timeline)

        assertThat(summary.first).isEqualTo(100.0)
        assertThat(summary.latest).isEqualTo(90.0)
        assertThat(summary.change!!).isCloseTo(-10.0, 1e-9)
        assertThat(summary.highest).isEqualTo(110.0)
        assertThat(summary.lowest).isEqualTo(90.0)
        assertThat(summary.records).isEqualTo(1)
        assertThat(summary.currentRecord?.value).isEqualTo(RecordValue(110.0, 5))
    }

    @Test
    fun aTotalShowsTheMainRecord() {
        val sets = listOf(pressSet(0, 5, 100.0))

        val summary = TrendSummary.of(points(TrendMetric.VOLUME, sets), TrendMetric.VOLUME, timelineOf(sets))

        assertThat(summary.currentRecord?.type).isEqualTo(RecordType.HEAVIEST)
    }
}
