package dk.rohden.denz.domain.workout

import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import org.junit.Test

class RequiredValuesTest {
    private fun fields(
        type: TrackingType,
        convention: WeightConvention = WeightConvention.Known.STACK,
    ) = RequiredValues.fields(type, convention)

    @Test
    fun eachTrackingTypeRequiresItsValues() {
        assertThat(fields(TrackingType.Known.REPS_WEIGHT)).isEqualTo(listOf(SetField.REPS, SetField.WEIGHT))
        assertThat(fields(TrackingType.Known.REPS_WEIGHT, WeightConvention.Known.ASSISTED))
            .isEqualTo(listOf(SetField.REPS, SetField.WEIGHT))
        assertThat(fields(TrackingType.Known.REPS)).isEqualTo(listOf(SetField.REPS))
        assertThat(fields(TrackingType.Known.DURATION)).isEqualTo(listOf(SetField.DURATION))
        assertThat(fields(TrackingType.Known.DISTANCE)).isEqualTo(listOf(SetField.DISTANCE))
        assertThat(fields(TrackingType.Known.DISTANCE_DURATION))
            .isEqualTo(listOf(SetField.DISTANCE, SetField.DURATION))
        assertThat(fields(TrackingType.Known.WEIGHT_DISTANCE)).isEqualTo(listOf(SetField.WEIGHT, SetField.DISTANCE))
        assertThat(fields(TrackingType.fromCode("new"))).isEmpty()
    }

    @Test
    fun theBodyweightConventionNeedsNoWeight() {
        assertThat(fields(TrackingType.Known.REPS_WEIGHT, WeightConvention.Known.BODYWEIGHT))
            .isEqualTo(listOf(SetField.REPS))
    }

    @Test
    fun aRunWithoutItsDurationMissesOnlyThat() {
        val run = workoutExercise("run", 0).copy(trackingType = TrackingType.Known.DISTANCE_DURATION)

        assertThat(RequiredValues.missing(run, SetValues(distanceM = 5_000.0))).isEqualTo(listOf(SetField.DURATION))
        assertThat(RequiredValues.missing(run, SetValues(distanceM = 5_000.0, durationSeconds = 1_500.0))).isEmpty()
    }
}
