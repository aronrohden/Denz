package dk.rohden.denz.domain.progress

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.progress.TrendMetric.ESTIMATED_1RM
import dk.rohden.denz.domain.progress.TrendMetric.FASTEST_PACE
import dk.rohden.denz.domain.progress.TrendMetric.HEAVIEST_LOAD
import dk.rohden.denz.domain.progress.TrendMetric.LEAST_ASSISTANCE
import dk.rohden.denz.domain.progress.TrendMetric.LONGEST_DISTANCE
import dk.rohden.denz.domain.progress.TrendMetric.LONGEST_DURATION
import dk.rohden.denz.domain.progress.TrendMetric.LONGEST_TIMED_DISTANCE
import dk.rohden.denz.domain.progress.TrendMetric.MOST_REPS
import dk.rohden.denz.domain.progress.TrendMetric.TOP_SET
import dk.rohden.denz.domain.progress.TrendMetric.TOTAL_DISTANCE
import dk.rohden.denz.domain.progress.TrendMetric.TOTAL_DURATION
import dk.rohden.denz.domain.progress.TrendMetric.TOTAL_REPS
import dk.rohden.denz.domain.progress.TrendMetric.VOLUME
import dk.rohden.denz.domain.records.RecordRules
import dk.rohden.denz.domain.workout.WorkoutExercise
import org.junit.Test

class TrendMetricTest {
    private fun metrics(
        trackingType: TrackingType.Known,
        convention: WeightConvention = WeightConvention.Known.TOTAL_INCL_BAR,
    ) = TrendMetric.forKey(trackingType, convention)

    @Test
    fun weightedLiftsOfferEstimatedOneRepMaxFirstThenTopSetAndVolume() {
        listOf(
            WeightConvention.Known.TOTAL_INCL_BAR,
            WeightConvention.Known.PER_HAND,
            WeightConvention.Known.SINGLE,
            WeightConvention.Known.STACK,
            WeightConvention.fromCode(WorkoutExercise.NO_CODE),
        ).forEach {
            assertThat(metrics(TrackingType.Known.REPS_WEIGHT, it), name = it.code)
                .containsExactly(ESTIMATED_1RM, TOP_SET, VOLUME)
        }
    }

    @Test
    fun otherConventionsAndTypesOfferTheirMetricsInOrder() {
        val reps = TrackingType.Known.REPS_WEIGHT

        assertThat(metrics(reps, WeightConvention.Known.WEIGHTED)).containsExactly(TOP_SET, VOLUME)
        assertThat(metrics(reps, WeightConvention.Known.ASSISTED)).containsExactly(LEAST_ASSISTANCE, TOTAL_REPS)
        assertThat(metrics(reps, WeightConvention.Known.BODYWEIGHT)).containsExactly(MOST_REPS, TOTAL_REPS)
        assertThat(metrics(TrackingType.Known.REPS)).containsExactly(MOST_REPS, TOTAL_REPS)
        assertThat(metrics(TrackingType.Known.DURATION)).containsExactly(LONGEST_DURATION, TOTAL_DURATION)
        assertThat(metrics(TrackingType.Known.DISTANCE)).containsExactly(LONGEST_DISTANCE, TOTAL_DISTANCE)
        assertThat(metrics(TrackingType.Known.DISTANCE_DURATION))
            .containsExactly(LONGEST_TIMED_DISTANCE, FASTEST_PACE)
        assertThat(metrics(TrackingType.Known.WEIGHT_DISTANCE)).containsExactly(HEAVIEST_LOAD, TOTAL_DISTANCE)
    }

    @Test
    fun unknownCodesOfferNoMetric() {
        assertThat(TrendMetric.forKey(TrackingType.Unknown("later"), WeightConvention.Known.STACK)).isEmpty()
        assertThat(metrics(TrackingType.Known.REPS_WEIGHT, WeightConvention.Unknown("later"))).isEmpty()
    }

    @Test
    fun everyMarkedMetricUsesARecordTheExerciseCanHaveAndTotalsHaveNone() {
        TrackingType.Known.entries.forEach { type ->
            WeightConvention.Known.entries.forEach { convention ->
                TrendMetric.forKey(type, convention).filterNot { it.isTotal }.forEach {
                    val records = RecordRules.typesFor(type, convention)
                    assertThat(it.recordType in records, name = "$type $convention $it").isEqualTo(true)
                }
            }
        }
        listOf(VOLUME, TOTAL_REPS, TOTAL_DURATION, TOTAL_DISTANCE).forEach { assertThat(it.recordType).isNull() }
    }
}
