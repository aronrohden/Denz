package dk.rohden.denz.domain.units

import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.domain.format.DecimalRejection
import org.junit.Test
import java.math.BigDecimal
import java.util.Locale

class UnitsTest {
    private val us = Locale.forLanguageTag("en-US")
    private val danish = Locale.forLanguageTag("da-DK")
    private val nonNegativeValues = BigDecimal.ZERO..BigDecimal("999")

    @Test
    fun defaultsToKilogramsAndKilometresForDenmark() {
        assertThat(defaultUnitsFor("DK")).isEqualTo(UnitDefaults(WeightUnit.KG, DistanceUnit.KM))
    }

    @Test
    fun defaultsToPoundsAndMilesForUnitedStates() {
        assertThat(defaultUnitsFor("US")).isEqualTo(UnitDefaults(WeightUnit.LB, DistanceUnit.MI))
    }

    @Test
    fun defaultsToPoundsAndMilesForLiberia() {
        assertThat(defaultUnitsFor("LR")).isEqualTo(UnitDefaults(WeightUnit.LB, DistanceUnit.MI))
    }

    @Test
    fun defaultsToPoundsAndMilesForMyanmar() {
        assertThat(defaultUnitsFor("MM")).isEqualTo(UnitDefaults(WeightUnit.LB, DistanceUnit.MI))
    }

    @Test
    fun defaultsToKilogramsAndMilesForUnitedKingdom() {
        assertThat(defaultUnitsFor("GB")).isEqualTo(UnitDefaults(WeightUnit.KG, DistanceUnit.MI))
    }

    @Test
    fun defaultsToKilogramsAndKilometresWhenCountryIsMissing() {
        assertThat(defaultUnitsFor(null)).isEqualTo(UnitDefaults(WeightUnit.KG, DistanceUnit.KM))
    }

    @Test
    fun formatsOneHundredKilogramsInPoundsForUnitedStates() {
        val formattedWeight = WeightUnit.LB.format(100.0, us, maxFractionDigits = 2)

        assertThat("$formattedWeight ${WeightUnit.LB.code}").isEqualTo("220.46 lb")
    }

    @Test
    fun formatsFiveThousandMetresInMilesForDenmark() {
        val formattedDistance = DistanceUnit.MI.format(5000.0, danish, maxFractionDigits = 2)

        assertThat("$formattedDistance ${DistanceUnit.MI.code}").isEqualTo("3,11 mi")
    }

    @Test
    fun enteredPoundsRoundTripThroughCanonicalKilograms() {
        val result =
            WeightUnit.LB.parseToCanonical(
                input = "45",
                locale = us,
                displayRange = nonNegativeValues,
                maxFractionDigits = 2,
            )
        val canonicalWeight = (result as UnitInputResult.Valid).canonicalValue
        val formattedWeight = WeightUnit.LB.format(canonicalWeight, us, maxFractionDigits = 2)

        assertThat("$formattedWeight ${WeightUnit.LB.code}").isEqualTo("45 lb")
    }

    @Test
    fun switchingWeightUnitsRoundTripsThroughCanonicalKilograms() {
        val storedWeightKilograms = 20.0

        val pounds = WeightUnit.LB.fromCanonical(storedWeightKilograms)
        val kilogramsAfterSwitchingBack = WeightUnit.LB.toCanonical(pounds)
        val displayedKilograms = WeightUnit.KG.format(kilogramsAfterSwitchingBack, us, maxFractionDigits = 2)

        assertThat(kilogramsAfterSwitchingBack).isEqualTo(storedWeightKilograms)
        assertThat("$displayedKilograms ${WeightUnit.KG.code}").isEqualTo("20 kg")
    }

    @Test
    fun enteredMilesConvertToCanonicalMetresUsingTheStrictLocaleParser() {
        val result =
            DistanceUnit.MI.parseToCanonical(
                input = "45",
                locale = us,
                displayRange = nonNegativeValues,
                maxFractionDigits = 2,
            )

        assertThat(result).isEqualTo(UnitInputResult.Valid(45.0 * 1609.344))
    }

    @Test
    fun distanceInputRejectsMalformedLocaleDecimals() {
        val result =
            DistanceUnit.MI.parseToCanonical(
                input = "45,0",
                locale = us,
                displayRange = nonNegativeValues,
                maxFractionDigits = 2,
            )

        assertThat(result).isEqualTo(UnitInputResult.Rejected(DecimalRejection.Malformed))
    }

    @Test
    fun unitCodesRemainStableTextValues() {
        assertThat(WeightUnit.KG.code).isEqualTo("kg")
        assertThat(WeightUnit.LB.code).isEqualTo("lb")
        assertThat(DistanceUnit.KM.code).isEqualTo("km")
        assertThat(DistanceUnit.MI.code).isEqualTo("mi")
    }

    @Test
    fun conversionsUseExactCanonicalFactors() {
        assertThat(WeightUnit.LB.toCanonical(1.0)).isEqualTo(0.45359237)
        assertThat(DistanceUnit.MI.toCanonical(1.0)).isEqualTo(1609.344)
        assertThat(DistanceUnit.KM.toCanonical(1.0)).isEqualTo(1000.0)
    }

    @Test
    fun weightInputUsesTheStrictLocaleParser() {
        val result =
            WeightUnit.LB.parseToCanonical(
                input = "45,0",
                locale = us,
                displayRange = nonNegativeValues,
                maxFractionDigits = 2,
            )

        assertThat(result).isEqualTo(UnitInputResult.Rejected(DecimalRejection.Malformed))
    }
}
