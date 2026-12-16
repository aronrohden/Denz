package dk.rohden.denz.domain.format

import assertk.assertThat
import assertk.assertions.isEqualTo
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

class DateTimeFormattingTest {
    private val danish = Locale.forLanguageTag("da-DK")
    private val copenhagen = ZoneId.of("Europe/Copenhagen")
    private val evening = Instant.parse("2026-12-15T17:30:00Z")

    @Test
    fun danishDateShowsTheDayBeforeTheMonth() {
        assertThat(formatDate(evening, copenhagen, "d.M.y", danish)).isEqualTo("15.12.2026")
    }

    @Test
    fun danishTimeUsesTheDanishTwentyFourHourFormat() {
        assertThat(formatTime(evening, copenhagen, "HH.mm", danish)).isEqualTo("18.30")
    }

    @Test
    fun usDateShowsTheMonthBeforeTheDayAndTimeUsesTwelveHours() {
        val us = Locale.forLanguageTag("en-US")
        val newYork = ZoneId.of("America/New_York")
        val sameEvening = Instant.parse("2026-12-15T23:30:00Z")

        assertThat(formatDate(sameEvening, newYork, "M/d/y", us)).isEqualTo("12/15/2026")
        assertThat(formatTime(sameEvening, newYork, "h:mm a", us)).isEqualTo("6:30 PM")
    }

    @Test
    fun theSuppliedZoneDecidesWhichDayAndHourIsShown() {
        val lateEvening = Instant.parse("2026-12-15T23:30:00Z")

        assertThat(formatDate(lateEvening, copenhagen, "d.M.y", danish)).isEqualTo("16.12.2026")
        assertThat(formatTime(lateEvening, copenhagen, "HH.mm", danish)).isEqualTo("00.30")
    }
}
