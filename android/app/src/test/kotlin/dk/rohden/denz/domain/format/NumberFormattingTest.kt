package dk.rohden.denz.domain.format

import assertk.assertThat
import assertk.assertions.isEqualTo
import org.junit.Test
import java.math.BigDecimal
import java.util.Locale

class NumberFormattingTest {
    private val danish = Locale.forLanguageTag("da-DK")
    private val us = Locale.forLanguageTag("en-US")

    @Test
    fun danishRegionUsesDotGroupingAndCommaDecimal() {
        assertThat(formatNumber(BigDecimal("10000"), danish, maxFractionDigits = 2)).isEqualTo("10.000")
        assertThat(formatNumber(BigDecimal("10000.5"), danish, maxFractionDigits = 2)).isEqualTo("10.000,5")
    }

    @Test
    fun usRegionUsesCommaGroupingAndDotDecimal() {
        assertThat(formatNumber(BigDecimal("10000.5"), us)).isEqualTo("10,000.5")
    }

    @Test
    fun danishRegionShowsNegativeAndZeroValues() {
        assertThat(formatNumber(BigDecimal("-2.5"), danish)).isEqualTo("-2,5")
        assertThat(formatNumber(BigDecimal("0"), danish)).isEqualTo("0")
    }

    @Test
    fun fractionDigitsAreLimitedToTheValueTypeMaximum() {
        assertThat(formatNumber(BigDecimal("1.234"), danish)).isEqualTo("1,23")
        assertThat(formatNumber(BigDecimal("1.234"), danish, maxFractionDigits = 1)).isEqualTo("1,2")
    }

    @Test
    fun trailingFractionZerosAreTrimmed() {
        assertThat(formatNumber(BigDecimal("10000.50"), danish)).isEqualTo("10.000,5")
        assertThat(formatNumber(BigDecimal("7.00"), danish)).isEqualTo("7")
    }

    @Test
    fun regionChangedFromUsToDanishFormatsWithDanishSeparators() {
        val value = BigDecimal("10000.5")
        assertThat(formatNumber(value, us)).isEqualTo("10,000.5")

        assertThat(formatNumber(value, danish)).isEqualTo("10.000,5")
    }
}
