package dk.rohden.denz.designsystem

import androidx.test.ext.junit.runners.AndroidJUnit4
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.domain.format.formatDate
import dk.rohden.denz.domain.format.formatTime
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class PlatformDatePatternsTest {
    private val zone = ZoneId.of("Europe/Copenhagen")
    private val evening = LocalDateTime.of(2026, 12, 15, 18, 30).atZone(zone).toInstant()

    private fun shown(
        languageTag: String,
        is24Hour: Boolean,
    ): Pair<String, String> {
        val settings = RegionalSettings.resolve(Locale.forLanguageTag(languageTag), is24Hour, zone)
        return formatDate(evening, zone, settings.datePattern, settings.locale) to
            formatTime(evening, zone, settings.timePattern, settings.locale)
    }

    @Test
    fun danishRegionOnTheAndroidRuntimeShowsDayBeforeMonthAndDottedTwentyFourHourTime() {
        assertThat(shown("da-DK", is24Hour = true)).isEqualTo("15. dec. 2026" to "18.30")
    }

    @Test
    fun usRegionOnTheAndroidRuntimeShowsMonthBeforeDayAndTwelveHourTime() {
        assertThat(shown("en-US", is24Hour = false)).isEqualTo("Dec 15, 2026" to "6:30 PM")
    }

    @Test
    fun twentyFourHourSettingOnTheAndroidRuntimeOverridesTheUsTwelveHourDefault() {
        assertThat(shown("en-US", is24Hour = true).second).isEqualTo("18:30")
    }
}
