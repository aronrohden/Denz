package dk.rohden.denz.domain.progress

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isCloseTo
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import dk.rohden.denz.domain.exercise.PbThreshold
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.records.recordSet
import dk.rohden.denz.domain.records.setup
import dk.rohden.denz.domain.records.trackedSet
import org.junit.Test
import java.time.LocalDate

class TrendSeriesTest {
    private val squats = listOf(pressSet(0, 5, 100.0), pressSet(0, 3, 105.0, 1), pressSet(0, 8, 95.0, 2))

    @Test
    fun aWorkoutHasOnePointWithItsTopSet() {
        val points = points(TrendMetric.TOP_SET, squats)

        assertThat(points.map { it.value }).containsExactly(105.0)
        assertThat(points.single().date).isEqualTo(LocalDate.parse("2027-01-05"))
    }

    @Test
    fun theEstimateIsTheBestOfTheWorkoutsSets() {
        // 95 kg × 8 estimates more than 105 kg × 3.
        assertThat(points(TrendMetric.ESTIMATED_1RM, squats).single().value).isCloseTo(95 * (1 + 8 / 30.0), 1e-9)
    }

    @Test
    fun aWarmUpNeverCountsAsTheBest() {
        val sets = listOf(warmUp(recordSet(0, 1, 120.0)), pressSet(0, 5, 100.0, 1))

        assertThat(points(TrendMetric.TOP_SET, sets).map { it.value }).containsExactly(100.0)
        assertThat(points(TrendMetric.VOLUME, sets).map { it.value }).containsExactly(620.0)
    }

    @Test
    fun aSetBelowTheRecordThresholdGivesNoBestOfPoint() {
        val points = points(TrendMetric.TOP_SET, listOf(pressSet(0, 3, 105.0)), setup(minReps = 5))

        assertThat(points).isEmpty()
    }

    @Test
    fun recordsAreMarkedAndTheFirstValueIsNot() {
        val sets = listOf(pressSet(0, 5, 100.0), pressSet(1, 5, 105.0), pressSet(2, 5, 102.5), pressSet(3, 5, 110.0))

        val points = points(TrendMetric.TOP_SET, sets)

        assertThat(points.map { it.value }).containsExactly(100.0, 105.0, 102.5, 110.0)
        assertThat(points.map { it.isRecord }).containsExactly(false, true, false, true)
    }

    @Test
    fun aTieIsNotMarked() {
        val points = points(TrendMetric.TOP_SET, listOf(pressSet(0, 5, 100.0), pressSet(1, 5, 100.0)))

        assertThat(points.map { it.isRecord }).containsExactly(false, false)
    }

    @Test
    fun volumeHasNoMarkers() {
        val points = points(TrendMetric.VOLUME, listOf(pressSet(0, 5, 100.0), pressSet(1, 5, 110.0)))

        assertThat(points.map { it.value }).containsExactly(500.0, 550.0)
        assertThat(points.map { it.isRecord }).containsExactly(false, false)
    }

    @Test
    fun weightedVolumeNeedsTheBodyweight() {
        val weighted = setup(convention = WeightConvention.Known.WEIGHTED)
        val sets = listOf(working(recordSet(0, 5, 10.0, convention = WeightConvention.Known.WEIGHTED)))

        assertThat(points(TrendMetric.VOLUME, sets, weighted)).isEmpty()
        assertThat(points(TrendMetric.VOLUME, sets, weighted) { _, _ -> 80.0 }.single().value).isEqualTo(450.0)
        assertThat(points(TrendMetric.TOP_SET, sets, weighted).single().value).isEqualTo(10.0)
    }

    @Test
    fun totalsAddUpEverySet() {
        val reps = setupOf(TrackingType.Known.REPS)
        val repsSets =
            listOf(
                warmUp(trackedSet(0, TrackingType.Known.REPS, reps = 5)),
                working(trackedSet(0, TrackingType.Known.REPS, reps = 12).copy(setId = "b")),
            )
        val timed = listOf(30.0, 45.0).map { working(trackedSet(0, TrackingType.Known.DURATION, seconds = it)) }
        val far = listOf(400.0, 800.0).map { working(trackedSet(0, TrackingType.Known.DISTANCE, metres = it)) }

        assertThat(points(TrendMetric.TOTAL_REPS, repsSets, reps).single().value).isEqualTo(17.0)
        assertThat(points(TrendMetric.MOST_REPS, repsSets, reps).single().value).isEqualTo(12.0)
        val duration = setupOf(TrackingType.Known.DURATION)
        assertThat(points(TrendMetric.TOTAL_DURATION, timed, duration).single().value).isEqualTo(75.0)
        assertThat(points(TrendMetric.LONGEST_DURATION, timed, duration).single().value).isEqualTo(45.0)
        val distance = setupOf(TrackingType.Known.DISTANCE)
        assertThat(points(TrendMetric.TOTAL_DISTANCE, far, distance).single().value).isEqualTo(1200.0)
        assertThat(points(TrendMetric.LONGEST_DISTANCE, far, distance).single().value).isEqualTo(800.0)
    }

    @Test
    fun theFastestPaceIsTheLowestOfSetsThatAreFarEnough() {
        val type = TrackingType.Known.DISTANCE_DURATION
        val run = setupOf(type, threshold = PbThreshold.MinDistance(1000.0))
        val sets =
            listOf(
                working(trackedSet(0, type, seconds = 360.0, metres = 1200.0)),
                working(trackedSet(0, type, seconds = 20.0, metres = 200.0).copy(setId = "sprint")),
                working(trackedSet(1, type, seconds = 240.0, metres = 1000.0)),
            )

        val paces = points(TrendMetric.FASTEST_PACE, sets, run)

        assertThat(paces.map { it.value }).containsExactly(0.3, 0.24)
        assertThat(paces.map { it.isRecord }).containsExactly(false, true)
        assertThat(points(TrendMetric.LONGEST_TIMED_DISTANCE, sets, run).first().value).isEqualTo(1200.0)
    }

    @Test
    fun leastAssistanceAndHeaviestLoadTakeTheBetterSet() {
        val assisted = setup(convention = WeightConvention.Known.ASSISTED)
        val sets =
            listOf(30.0, 20.0).mapIndexed { at, weight ->
                working(recordSet(0, 5, weight, at, convention = WeightConvention.Known.ASSISTED))
            }
        val carry = setupOf(TrackingType.Known.WEIGHT_DISTANCE)
        val carries =
            listOf(40.0, 60.0).map {
                working(trackedSet(0, TrackingType.Known.WEIGHT_DISTANCE, weightKg = it, metres = 20.0))
            }

        assertThat(points(TrendMetric.LEAST_ASSISTANCE, sets, assisted).single().value).isEqualTo(20.0)
        assertThat(points(TrendMetric.HEAVIEST_LOAD, carries, carry).single().value).isEqualTo(60.0)
    }

    @Test
    fun setsLoggedAnotherWayOrOutOfRangeAreLeftOut() {
        val sets =
            listOf(
                pressSet(0, 5, 100.0),
                working(recordSet(1, 5, 40.0, convention = WeightConvention.Known.PER_HAND)),
                pressSet(2, 5, -1.0),
            )

        assertThat(points(TrendMetric.TOP_SET, sets).map { it.workoutId }).containsExactly("workout-0")
    }

    @Test
    fun aWorkoutIsDatedInTheZoneItWasLoggedIn() {
        val set = pressSet(0, 5, 100.0).copy(zoneId = "Pacific/Auckland")
        val invalid = pressSet(1, 5, 100.0).copy(zoneId = "Nowhere/Else")

        assertThat(points(TrendMetric.TOP_SET, listOf(invalid, set)).map { it.date })
            .containsExactly(LocalDate.parse("2027-01-05"), LocalDate.parse("2027-01-06"))
    }
}
