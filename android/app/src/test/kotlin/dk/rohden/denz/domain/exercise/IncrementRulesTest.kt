package dk.rohden.denz.domain.exercise

import assertk.assertThat
import assertk.assertions.isCloseTo
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isTrue
import dk.rohden.denz.domain.format.DecimalRejection
import dk.rohden.denz.domain.units.UnitInputResult
import dk.rohden.denz.domain.units.WeightUnit
import org.junit.Test
import java.util.Locale

private val DANISH: Locale = Locale.forLanguageTag("da-DK")
private val AMERICAN: Locale = Locale.US

class IncrementRulesTest {
    private fun kilograms(
        input: String,
        locale: Locale,
        unit: WeightUnit = WeightUnit.KG,
    ): Double {
        val result = parseIncrement(input, locale, unit)
        assertThat(result, name = "$locale $input").isInstanceOf<UnitInputResult.Valid>()
        return (result as UnitInputResult.Valid).canonicalValue
    }

    private fun rejection(
        input: String,
        locale: Locale,
        unit: WeightUnit = WeightUnit.KG,
    ) = (parseIncrement(input, locale, unit) as? UnitInputResult.Rejected)?.reason

    @Test
    fun aDanishCommaAndADotAreBothReadInDanish() {
        assertThat(kilograms("1,25", DANISH)).isEqualTo(1.25)
        assertThat(kilograms("1.25", DANISH)).isEqualTo(1.25)
    }

    @Test
    fun onlyADotIsReadInAmerican() {
        assertThat(kilograms("1.25", AMERICAN)).isEqualTo(1.25)
        assertThat(rejection("1,25", AMERICAN)).isEqualTo(DecimalRejection.Malformed)
    }

    @Test
    fun poundsAreStoredAsKilograms() {
        assertThat(kilograms("5.51", AMERICAN, WeightUnit.LB)).isCloseTo(2.499, 0.001)
        assertThat(kilograms("5,5", DANISH, WeightUnit.LB)).isCloseTo(2.495, 0.001)
    }

    @Test
    fun theRangeIsAboveZeroAndUpToFiftyKilogramsOrTheSameInPounds() {
        listOf(DANISH, AMERICAN).forEach { locale ->
            assertThat(kilograms("50", locale)).isEqualTo(50.0)
            assertThat(kilograms("110.23", locale, WeightUnit.LB)).isCloseTo(49.999, 0.001)
            listOf("0", "-2", "60", "50.01").forEach {
                assertThat(rejection(it, locale), name = it).isEqualTo(DecimalRejection.OutOfRange)
            }
            assertThat(rejection("110.24", locale, WeightUnit.LB)).isEqualTo(DecimalRejection.OutOfRange)
        }
    }

    @Test
    fun atMostTwoFractionDigitsAndOnlyNumbersAreAccepted() {
        assertThat(rejection("1,125", DANISH)).isEqualTo(DecimalRejection.TooPrecise)
        assertThat(rejection("1.125", AMERICAN)).isEqualTo(DecimalRejection.TooPrecise)
        assertThat(rejection("abc", DANISH)).isEqualTo(DecimalRejection.Malformed)
        assertThat(rejection("", AMERICAN)).isEqualTo(DecimalRejection.Empty)
    }

    @Test
    fun aStoredStepHasTheSameBounds() {
        assertThat(isValidIncrementKg(0.01)).isTrue()
        assertThat(isValidIncrementKg(50.0)).isTrue()
        assertThat(isValidIncrementKg(0.0)).isFalse()
        assertThat(isValidIncrementKg(50.01)).isFalse()
        assertThat(isValidIncrementKg(Double.NaN)).isFalse()
    }

    @Test
    fun equipmentNamesAreTrimmedAndComparedWithoutCaseInEveryLanguage() {
        val before = Locale.getDefault()
        try {
            listOf(DANISH, AMERICAN).forEach { locale ->
                Locale.setDefault(locale)
                val others = listOf(ExistingName("Cable", archived = false))

                assertThat(validateName("CABLE", others), name = "$locale")
                    .isEqualTo(NameResult.Invalid(NameError.DUPLICATE))
                assertThat(validateName("  EZ Bar ", others), name = "$locale")
                    .isEqualTo(NameResult.Valid("EZ Bar"))
            }
        } finally {
            Locale.setDefault(before)
        }
    }
}
