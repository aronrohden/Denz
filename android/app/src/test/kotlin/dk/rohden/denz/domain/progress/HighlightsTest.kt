package dk.rohden.denz.domain.progress

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import dk.rohden.denz.domain.records.PRESS
import dk.rohden.denz.domain.records.RecordSet
import dk.rohden.denz.domain.records.RecordTimeline
import dk.rohden.denz.domain.records.RecordType
import dk.rohden.denz.domain.records.recordSet
import dk.rohden.denz.domain.records.setup
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class HighlightsTest {
    private data class Badge(
        val name: String,
        override val achievedAt: Instant,
    ) : Earned

    private val today = LocalDate.of(2027, 1, 31)

    private fun date(set: RecordSet) = LocalDate.ofInstant(set.startedAt, ZoneOffset.UTC)

    // [daysAgo] is counted from today; each set is the only one of its workout.
    private fun set(
        daysAgo: Int,
        weightKg: Double,
        reps: Int = 5,
    ): RecordSet {
        val startedAt = today.minusDays(daysAgo.toLong()).atTime(12, 0).toInstant(ZoneOffset.UTC)
        return recordSet(0, reps, weightKg)
            .copy(setId = "$daysAgo", workoutId = "$daysAgo", startedAt = startedAt, completedAt = startedAt)
    }

    private fun select(
        vararg sets: RecordSet,
        achievements: List<Badge> = emptyList(),
    ) = Highlights.select(
        listOf(RecordTimeline.fold(PRESS, sets.toList(), setup())),
        sets.associate { it.workoutId to date(it) },
        today,
        achievements,
    )

    private fun List<Highlight<Badge>>.records() = filterIsInstance<Highlight.Record>()

    private fun List<Highlight<Badge>>.heaviest() = records().filter { it.event.type == RecordType.HEAVIEST }

    @Test
    fun aRecentRecordIsListedWithTheMetricThatItMarks() {
        val highlights = select(set(40, 80.0), set(3, 85.0))

        val heaviest = highlights.heaviest().single()
        assertThat(heaviest.event.value.weightKg).isEqualTo(85.0)
        assertThat(heaviest.event.value.reps).isEqualTo(5)
        assertThat(heaviest.date).isEqualTo(today.minusDays(3))
        assertThat(heaviest.metric).isEqualTo(TrendMetric.TOP_SET)
        assertThat(highlights.records().single { it.event.type == RecordType.E1RM }.metric)
            .isEqualTo(TrendMetric.ESTIMATED_1RM)
    }

    @Test
    fun onlyTheLatestRecordOfATypeIsListedAndNeverMostRepsAtAWeight() {
        val highlights = select(set(40, 90.0), set(20, 100.0), set(5, 105.0), set(1, 105.0, reps = 6))

        assertThat(highlights.heaviest().map { it.event.value.weightKg }).containsExactly(105.0)
        assertThat(highlights.records().map { it.event.type }).containsExactly(RecordType.E1RM, RecordType.HEAVIEST)
        assertThat(highlights.heaviest().single().date).isEqualTo(today.minusDays(5))
    }

    @Test
    fun thirtyDaysCountTodayAndTwentyNineBefore() {
        assertThat(select(set(60, 80.0), set(29, 85.0)).heaviest().size).isEqualTo(1)
        assertThat(select(set(60, 80.0), set(0, 85.0)).heaviest().size).isEqualTo(1)
        assertThat(select(set(60, 80.0), set(30, 85.0))).isEmpty()
        assertThat(select(set(60, 80.0), set(31, 85.0))).isEmpty()
    }

    @Test
    fun aFirstValueIsNotARecord() {
        assertThat(select(set(2, 140.0))).isEmpty()
    }

    @Test
    fun achievementsAreMergedWithTheRecordsNewestFirst() {
        val yesterday = Badge("yesterday", today.minusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC))
        val older = Badge("older", today.minusDays(10).atStartOfDay().toInstant(ZoneOffset.UTC))

        val highlights = select(set(40, 80.0), set(4, 85.0), achievements = listOf(older, yesterday))

        assertThat(highlights.map { (it as? Highlight.Achievement)?.achievement?.name })
            .containsExactly("yesterday", null, null, "older")
    }
}
