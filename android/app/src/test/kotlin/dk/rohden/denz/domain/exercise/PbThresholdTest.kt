package dk.rohden.denz.domain.exercise

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.domain.format.DecimalRejection
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitInputResult
import org.junit.Test
import java.util.Locale

private val DANISH = Locale.forLanguageTag("da-DK")

class PbThresholdTest {
    private fun effective(
        type: TrackingType,
        reps: Int? = null,
        metres: Double? = null,
        default: Int = 3,
    ) = effectivePbThreshold(type, reps, metres, default)

    @Test
    fun repsTimesWeightFollowsTheDefaultUntilAnOptionHasItsOwnMinimum() {
        val type = TrackingType.Known.REPS_WEIGHT

        assertThat(effective(type)).isEqualTo(PbThreshold.MinReps(3, followsDefault = true))
        assertThat(effective(type, reps = 8)).isEqualTo(PbThreshold.MinReps(8, followsDefault = false))
        assertThat(effective(type, reps = 0)).isEqualTo(PbThreshold.MinReps(3, followsDefault = true))
        assertThat(effective(type, reps = 51)).isEqualTo(PbThreshold.MinReps(3, followsDefault = true))
    }

    @Test
    fun theDistanceTypesCountAnyDistanceUntilAnOptionHasItsOwnMinimum() {
        listOf(TrackingType.Known.DISTANCE_DURATION, TrackingType.Known.WEIGHT_DISTANCE).forEach { type ->
            assertThat(effective(type)).isEqualTo(PbThreshold.MinDistance(null))
            assertThat(effective(type, metres = 5000.0)).isEqualTo(PbThreshold.MinDistance(5000.0))
            assertThat(effective(type, metres = -1.0)).isEqualTo(PbThreshold.MinDistance(null))
        }
    }

    @Test
    fun theOtherTrackingTypesHaveNoThreshold() {
        listOf(
            TrackingType.Known.REPS,
            TrackingType.Known.DURATION,
            TrackingType.Known.DISTANCE,
            TrackingType.Unknown("carry_time"),
        ).forEach { assertThat(effective(it, reps = 8, metres = 5000.0)).isNull() }
    }

    @Test
    fun minimumRepsGoFromOneToFifty() {
        assertThat(0 in PB_MIN_REPS).isFalse()
        assertThat(1 in PB_MIN_REPS).isTrue()
        assertThat(50 in PB_MIN_REPS).isTrue()
        assertThat(51 in PB_MIN_REPS).isFalse()
    }

    private fun rejected(reason: DecimalRejection) = UnitInputResult.Rejected(reason)

    @Test
    fun aDistanceIsReadInTheShownUnitAndStoredInMetres() {
        assertThat(parsePbDistance("5", DANISH, DistanceUnit.KM)).isEqualTo(UnitInputResult.Valid(5000.0))
        assertThat(parsePbDistance("2,5", DANISH, DistanceUnit.KM)).isEqualTo(UnitInputResult.Valid(2500.0))
        assertThat(parsePbDistance("1", Locale.US, DistanceUnit.MI)).isEqualTo(UnitInputResult.Valid(1609.344))
        assertThat(parsePbDistance("1000", Locale.US, DistanceUnit.MI)).isEqualTo(UnitInputResult.Valid(1_609_344.0))
    }

    @Test
    fun aDistanceIsMoreThanZeroAndAtMostAThousandWithThreeDecimals() {
        listOf("0", "-1", "1000,001").forEach {
            assertThat(parsePbDistance(it, DANISH, DistanceUnit.KM))
                .isEqualTo(rejected(DecimalRejection.OutOfRange))
        }
        assertThat(parsePbDistance("1,0001", DANISH, DistanceUnit.KM))
            .isEqualTo(rejected(DecimalRejection.TooPrecise))
    }

    @Test
    fun theTextToEditHasNoGrouping() {
        assertThat(pbDistanceEntryText(5000.0, DANISH, DistanceUnit.KM)).isEqualTo("5")
        assertThat(pbDistanceEntryText(1_000_000.0, DANISH, DistanceUnit.KM)).isEqualTo("1000")
    }
}
