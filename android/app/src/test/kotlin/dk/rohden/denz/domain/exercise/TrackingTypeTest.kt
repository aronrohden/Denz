package dk.rohden.denz.domain.exercise

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import org.junit.Test

class TrackingTypeTest {
    @Test
    fun eachTrackingTypeRecordsItsValues() {
        assertThat(
            TrackingType.Known.entries
                .associate { it.code to it.metrics }
                .entries
                .map { it.key to it.value },
        ).containsExactly(
            "reps_weight" to MetricSet(reps = true, weight = true),
            "reps" to MetricSet(reps = true),
            "duration" to MetricSet(time = true),
            "distance" to MetricSet(distance = true),
            "distance_duration" to MetricSet(time = true, distance = true),
            "weight_distance" to MetricSet(weight = true, distance = true),
        )
    }

    @Test
    fun eachTrackingTypeHasItsDefaultIconAndThresholdKind() {
        assertThat(TrackingType.Known.entries.map { it.defaultIcon.code }).isEqualTo(
            TrackingType.Known.entries.map { it.code },
        )
        assertThat(TrackingType.Known.entries.map { it.pbThreshold }).containsExactly(
            PbThresholdKind.MIN_REPS,
            PbThresholdKind.NONE,
            PbThresholdKind.NONE,
            PbThresholdKind.NONE,
            PbThresholdKind.MIN_DISTANCE,
            PbThresholdKind.MIN_DISTANCE,
        )
    }

    @Test
    fun conventionsApplyOnlyToTrackingTypesWithWeight() {
        assertThat(TrackingType.Known.entries.filter { it.recordsWeight })
            .containsExactly(TrackingType.Known.REPS_WEIGHT, TrackingType.Known.WEIGHT_DISTANCE)
        assertThat(TrackingType.Unknown("tempo").recordsWeight).isFalse()
    }

    @Test
    fun anUnknownCodeIsKeptAsItIs() {
        assertThat(TrackingType.fromCode("tempo")).isEqualTo(TrackingType.Unknown("tempo"))
        assertThat(TrackingType.fromCode("tempo").code).isEqualTo("tempo")
        assertThat(TrackingType.Known.entries.all { TrackingType.fromCode(it.code) == it }).isTrue()
        assertThat(ExerciseIcon.fromCode("rocket")).isNull()
    }
}
