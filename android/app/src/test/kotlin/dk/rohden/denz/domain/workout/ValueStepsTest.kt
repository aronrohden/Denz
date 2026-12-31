package dk.rohden.denz.domain.workout

import assertk.assertThat
import assertk.assertions.isCloseTo
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import dk.rohden.denz.domain.gym.PlateSet
import dk.rohden.denz.domain.gym.WeightProfile
import dk.rohden.denz.domain.gym.WeightRange
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import org.junit.Test

private val METRIC = UnitDefaults(WeightUnit.KG, DistanceUnit.KM)
private val IMPERIAL = UnitDefaults(WeightUnit.LB, DistanceUnit.MI)

class ValueStepsTest {
    private val dumbbells = WeightProfile.Range(WeightRange(2.0, 40.0, 2.0))

    private fun weight(
        value: Double?,
        profile: WeightProfile?,
        units: UnitDefaults = METRIC,
    ) = ValueSteps.of(SetField.WEIGHT, value, profile, units)

    @Test
    fun aRangeStepsAlongTheRackAndStopsAtItsEnds() {
        assertThat(weight(20.0, dumbbells)).isEqualTo(Steps(down = 18.0, up = 22.0))
        assertThat(weight(40.0, dumbbells)).isEqualTo(Steps(down = 38.0, up = null))
        assertThat(weight(2.0, dumbbells)).isEqualTo(Steps(down = null, up = 4.0))
        assertThat(weight(null, dumbbells)).isEqualTo(Steps(down = null, up = 2.0))
    }

    @Test
    fun aBarStepsByTheSmallestPlatePair() {
        val bar = WeightProfile.Bar(20.0, PlateSet.Unlimited(WeightUnit.KG))
        assertThat(weight(60.0, bar)?.up).isEqualTo(62.5)
        assertThat(weight(20.0, bar)?.down).isNull()
    }

    @Test
    fun anIncrementStepsFromTheShownWeight() {
        val machine = WeightProfile.Increment(5.0)
        assertThat(weight(40.0, machine)).isEqualTo(Steps(down = 35.0, up = 45.0))
        assertThat(weight(0.0, machine)?.down).isNull()
        assertThat(weight(1_000.0, machine)?.up).isNull()
    }

    @Test
    fun aWeightWithoutStepsHasNoButtons() {
        assertThat(weight(40.0, WeightProfile.Free)).isNull()
        assertThat(weight(40.0, null)).isNull()
    }

    @Test
    fun poundsStepAlongAPoundRack() {
        val pound = WeightUnit.LB
        val rack =
            WeightProfile.Range(WeightRange(pound.toCanonical(5.0), pound.toCanonical(100.0), pound.toCanonical(5.0)))

        val up = weight(pound.toCanonical(50.0), rack, IMPERIAL)?.up

        assertThat(up).isNotNull().isCloseTo(pound.toCanonical(55.0), 0.001)
    }

    @Test
    fun repsStepByOneWithinOneAndAThousand() {
        fun reps(value: Double?) = ValueSteps.of(SetField.REPS, value, null, METRIC)
        assertThat(reps(8.0)).isEqualTo(Steps(down = 7.0, up = 9.0))
        assertThat(reps(1.0)).isEqualTo(Steps(down = null, up = 2.0))
        assertThat(reps(1_000.0)).isEqualTo(Steps(down = 999.0, up = null))
        assertThat(reps(null)).isEqualTo(Steps(down = null, up = 1.0))
    }

    @Test
    fun durationsStepByFiveSecondsAndStopAtTheEnds() {
        fun duration(value: Double) = ValueSteps.of(SetField.DURATION, value, null, METRIC)
        assertThat(duration(60.0)).isEqualTo(Steps(down = 55.0, up = 65.0))
        assertThat(duration(3.0)).isEqualTo(Steps(down = 1.0, up = 8.0))
        assertThat(duration(1.0)?.down).isNull()
        assertThat(duration(86_400.0)?.up).isNull()
    }

    @Test
    fun distancesStepByATenthOfTheShownUnit() {
        fun distance(
            value: Double,
            units: UnitDefaults,
        ) = ValueSteps.of(SetField.DISTANCE, value, null, units)

        assertThat(distance(5_000.0, METRIC)).isEqualTo(Steps(down = 4_900.0, up = 5_100.0))
        assertThat(distance(DistanceUnit.MI.toCanonical(1.0), IMPERIAL)?.up)
            .isNotNull()
            .isCloseTo(DistanceUnit.MI.toCanonical(1.1), 0.001)
        assertThat(distance(1.0, METRIC)?.down).isNull()
        assertThat(distance(1_000_000.0, METRIC)?.up).isNull()
    }
}
