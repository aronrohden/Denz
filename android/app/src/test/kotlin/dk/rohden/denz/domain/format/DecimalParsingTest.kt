package dk.rohden.denz.domain.format

import assertk.assertThat
import assertk.assertions.isEqualTo
import org.junit.Test
import java.math.BigDecimal
import java.util.Locale

class DecimalParsingTest {
    private val danish = Locale.forLanguageTag("da-DK")
    private val us = Locale.forLanguageTag("en-US")
    private val zeroTo999 = BigDecimal("0")..BigDecimal("999")

    private fun parse(
        input: String,
        locale: Locale,
        range: ClosedRange<BigDecimal> = zeroTo999,
        maxFractionDigits: Int = 2,
    ): DecimalParseResult = parseDecimal(input, locale, range, maxFractionDigits)

    private fun accepted(value: String) = DecimalParseResult.Valid(BigDecimal(value))

    private fun rejected(reason: DecimalRejection) = DecimalParseResult.Rejected(reason)

    @Test
    fun danishCommaInputIsAccepted() {
        assertThat(parse("62,5", danish)).isEqualTo(accepted("62.5"))
    }

    @Test
    fun danishDotInputIsAcceptedAndShownBackWithComma() {
        val result = parse("62.5", danish)

        assertThat(result).isEqualTo(accepted("62.5"))
        assertThat(formatNumber((result as DecimalParseResult.Valid).value, danish)).isEqualTo("62,5")
    }

    @Test
    fun usInputIsAccepted() {
        assertThat(parse("62.5", us)).isEqualTo(accepted("62.5"))
    }

    @Test
    fun usCommaInputIsRejected() {
        assertThat(parse("62,5", us)).isEqualTo(rejected(DecimalRejection.Malformed))
    }

    @Test
    fun repeatedSeparatorsLettersAndGroupingAreMalformed() {
        listOf("1,2,3", "abc", "1.000,5").forEach { input ->
            assertThat(parse(input, danish)).isEqualTo(rejected(DecimalRejection.Malformed))
        }
    }

    @Test
    fun nonAsciiDigitsAreMalformed() {
        listOf("٣", "٦٢,٥", "１２", "6２").forEach { input ->
            assertThat(parse(input, danish)).isEqualTo(rejected(DecimalRejection.Malformed))
        }
    }

    @Test
    fun emptyInputIsRejectedAsEmpty() {
        assertThat(parse("", danish)).isEqualTo(rejected(DecimalRejection.Empty))
    }

    @Test
    fun valueAboveTheFieldRangeIsRejectedAsOutOfRange() {
        assertThat(parse("1000", us)).isEqualTo(rejected(DecimalRejection.OutOfRange))
    }

    @Test
    fun moreFractionDigitsThanTheFieldAllowsIsRejectedAsTooPrecise() {
        assertThat(parse("2.555", us)).isEqualTo(rejected(DecimalRejection.TooPrecise))
    }

    @Test
    fun surroundingSpacesAreIgnored() {
        assertThat(parse(" 80 ", us)).isEqualTo(accepted("80"))
    }

    @Test
    fun dotInACommaRegionIsADecimalSeparatorNeverGrouping() {
        val result = parse("10.000", danish)

        assertThat(result).isEqualTo(accepted("10.000"))
        assertThat(formatNumber((result as DecimalParseResult.Valid).value, danish)).isEqualTo("10")
    }

    @Test
    fun inputOf33CharactersIsRejectedAsTooLong() {
        assertThat(parse("1".repeat(33), us)).isEqualTo(rejected(DecimalRejection.TooLong))
    }

    @Test
    fun inputOf32CharactersIsAccepted() {
        val value = "0." + "1".repeat(30)

        assertThat(value.length).isEqualTo(32)
        assertThat(parse(value, us, maxFractionDigits = 30)).isEqualTo(accepted(value))
    }

    @Test
    fun spacesCountTowardTheLengthLimit() {
        val input = " ".repeat(15) + "80" + " ".repeat(16)

        assertThat(input.length).isEqualTo(33)
        assertThat(parse(input, us)).isEqualTo(rejected(DecimalRejection.TooLong))
    }

    @Test
    fun negativeValueIsAcceptedWhenTheFieldRangeAllowsIt() {
        val range = BigDecimal("-10")..BigDecimal("10")

        assertThat(parse("-2,5", danish, range)).isEqualTo(accepted("-2.5"))
    }

    @Test
    fun negativeValueIsOutOfRangeForANonNegativeField() {
        assertThat(parse("-5", us)).isEqualTo(rejected(DecimalRejection.OutOfRange))
    }

    @Test
    fun exponentsAndPlusSignsAreMalformed() {
        listOf("1e5", "1E+2", "+5").forEach { input ->
            assertThat(parse(input, us)).isEqualTo(rejected(DecimalRejection.Malformed))
        }
    }

    @Test
    fun trailingFractionZerosDoNotCountAsPrecision() {
        assertThat(parse("2.50", us, maxFractionDigits = 1)).isEqualTo(accepted("2.50"))
    }
}
