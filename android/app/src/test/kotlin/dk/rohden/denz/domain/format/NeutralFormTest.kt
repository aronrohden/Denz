package dk.rohden.denz.domain.format

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.Locale

class NeutralFormTest {
    private val originalDefault = Locale.getDefault()

    @Before
    fun regionIsDanish() {
        Locale.setDefault(Locale.forLanguageTag("da-DK"))
    }

    @After
    fun restoreRegion() {
        Locale.setDefault(originalDefault)
    }

    @Test
    fun danishRegionWritesTheDecimalAndTheDateInNeutralForm() {
        assertThat(formatNeutral(BigDecimal("10000.5"))).isEqualTo("10000.5")
        assertThat(formatNeutral(LocalDate.of(2026, 12, 15))).isEqualTo("2026-12-15")
    }

    @Test
    fun nonAsciiDigitsAreNotNeutralDecimals() {
        listOf("٣", "٦٢.٥", "１２", "6.２").forEach { text -> assertThat(parseNeutralDecimal(text)).isNull() }
    }

    @Test
    fun anInstantIsWrittenAsIso8601InUtc() {
        assertThat(formatNeutral(Instant.parse("2026-12-15T17:30:00Z"))).isEqualTo("2026-12-15T17:30:00Z")
    }

    @Test
    fun valuesWrittenUnderUsAreReadBackUnderDanishAsTheSameValues() {
        val value = BigDecimal("10000.5")
        val date = LocalDate.of(2026, 12, 15)
        val instant = Instant.parse("2026-12-15T17:30:00.250Z")
        Locale.setDefault(Locale.forLanguageTag("en-US"))
        val written = Triple(formatNeutral(value), formatNeutral(date), formatNeutral(instant))

        Locale.setDefault(Locale.forLanguageTag("da-DK"))

        assertThat(parseNeutralDecimal(written.first)).isEqualTo(value)
        assertThat(parseNeutralDate(written.second)).isEqualTo(date)
        assertThat(parseNeutralInstant(written.third)).isEqualTo(instant)
    }

    @Test
    fun aCommaDecimalAndADayFirstDateAreRejectedAsInvalid() {
        assertThat(parseNeutralDecimal("10,5")).isNull()
        assertThat(parseNeutralDate("15-12-2026")).isNull()
    }

    @Test
    fun decimalsWithGroupingExponentSignPaddingOrNoDigitsAreRejected() {
        listOf("1,000.5", "1e3", "+5", " 5", "5.", ".5", "", "abc").forEach { input ->
            assertThat(parseNeutralDecimal(input), name = "decimal \"$input\"").isNull()
        }
    }

    @Test
    fun datesAndInstantsThatAreNotStrictIso8601AreRejected() {
        assertThat(parseNeutralDate("2026-12-5")).isNull()
        assertThat(parseNeutralDate("2026-02-30")).isNull()
        assertThat(parseNeutralInstant("2026-12-15")).isNull()
        assertThat(parseNeutralInstant("2026-12-15T17:30:00")).isNull()
    }

    @Test
    fun negativeAndTrailingZeroDecimalsKeepTheirExactValue() {
        assertThat(parseNeutralDecimal("-2.50")).isEqualTo(BigDecimal("-2.50"))
        assertThat(formatNeutral(BigDecimal("1E+3"))).isEqualTo("1000")
    }
}
