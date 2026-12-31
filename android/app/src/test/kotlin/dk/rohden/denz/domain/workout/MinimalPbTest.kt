package dk.rohden.denz.domain.workout

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.domain.exercise.PbThreshold
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import org.junit.Test

class MinimalPbTest {
    private fun pb(
        trackingType: TrackingType.Known,
        vararg completed: SetValues,
        convention: WeightConvention.Known = WeightConvention.Known.TOTAL_INCL_BAR,
        threshold: PbThreshold? = null,
    ) = MinimalPb.of(trackingType, convention, threshold, completed.toList())

    private fun minReps(reps: Int) = PbThreshold.MinReps(reps, followsDefault = false)

    private fun minDistance(metres: Double) = PbThreshold.MinDistance(metres)

    @Test
    fun theHeaviestWeightWithTheMinimumRepsWins() {
        val best =
            pb(
                TrackingType.Known.REPS_WEIGHT,
                SetValues(3, 90.0),
                SetValues(5, 80.0),
                SetValues(8, 70.0),
                threshold = minReps(5),
            )

        assertThat(best).isEqualTo(SetValues(5, 80.0))
    }

    @Test
    fun ofTheSameWeightTheMostRepsWin() {
        val best = pb(TrackingType.Known.REPS_WEIGHT, SetValues(5, 80.0), SetValues(7, 80.0))

        assertThat(best).isEqualTo(SetValues(7, 80.0))
    }

    @Test
    fun noSetWithTheMinimumRepsIsNoPb() {
        assertThat(pb(TrackingType.Known.REPS_WEIGHT, SetValues(3, 90.0), threshold = minReps(5))).isNull()
    }

    @Test
    fun theLeastAssistanceWins() {
        val best =
            pb(
                TrackingType.Known.REPS_WEIGHT,
                SetValues(8, 30.0),
                SetValues(5, 20.0),
                convention = WeightConvention.Known.ASSISTED,
            )

        assertThat(best).isEqualTo(SetValues(5, 20.0))
    }

    @Test
    fun atBodyweightTheMostRepsWin() {
        val best =
            pb(
                TrackingType.Known.REPS_WEIGHT,
                SetValues(reps = 8),
                SetValues(reps = 12),
                convention = WeightConvention.Known.BODYWEIGHT,
                threshold = minReps(5),
            )

        assertThat(best).isEqualTo(SetValues(reps = 12))
    }

    @Test
    fun theMostRepsTheLongestTimeAndTheLongestDistanceWin() {
        assertThat(pb(TrackingType.Known.REPS, SetValues(reps = 20), SetValues(reps = 25)))
            .isEqualTo(SetValues(reps = 25))
        assertThat(
            pb(TrackingType.Known.DURATION, SetValues(durationSeconds = 90.0), SetValues(durationSeconds = 60.0)),
        ).isEqualTo(SetValues(durationSeconds = 90.0))
        assertThat(pb(TrackingType.Known.DISTANCE, SetValues(distanceM = 400.0), SetValues(distanceM = 800.0)))
            .isEqualTo(SetValues(distanceM = 800.0))
    }

    @Test
    fun forDistanceAndDurationTheLongestDistanceWins() {
        val long = SetValues(distanceM = 10_000.0, durationSeconds = 3_600.0)
        val short = SetValues(distanceM = 5_000.0, durationSeconds = 1_500.0)

        assertThat(pb(TrackingType.Known.DISTANCE_DURATION, short, long)).isEqualTo(long)
        // The option's minimum distance does not limit the longest distance.
        assertThat(pb(TrackingType.Known.DISTANCE_DURATION, short, threshold = minDistance(8_000.0))).isEqualTo(short)
    }

    @Test
    fun forWeightAndDistanceTheHeaviestOverTheMinimumDistanceWins() {
        val best =
            pb(
                TrackingType.Known.WEIGHT_DISTANCE,
                SetValues(weightKg = 100.0, distanceM = 10.0),
                SetValues(weightKg = 80.0, distanceM = 40.0),
                SetValues(weightKg = 60.0, distanceM = 50.0),
                threshold = minDistance(20.0),
            )

        assertThat(best).isEqualTo(SetValues(weightKg = 80.0, distanceM = 40.0))
    }

    @Test
    fun anUnknownTrackingTypeHasNoPb() {
        assertThat(
            MinimalPb.of(
                TrackingType.Unknown("later"),
                WeightConvention.Known.STACK,
                null,
                listOf(SetValues(8, 80.0)),
            ),
        ).isNull()
    }
}
