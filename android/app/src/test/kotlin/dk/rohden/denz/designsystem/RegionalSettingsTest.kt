package dk.rohden.denz.designsystem

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.domain.format.formatDate
import dk.rohden.denz.domain.format.formatTime
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
class RegionalSettingsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun RegionalSettings.shownDate(): String = formatDate(evening(), zone, datePattern, locale)

    private fun RegionalSettings.shownTime(): String = formatTime(evening(), zone, timePattern, locale)

    private fun RegionalSettings.evening(): Instant = LocalDateTime.of(2026, 12, 15, 18, 30).atZone(zone).toInstant()

    private fun setTwentyFourHourSetting(value: String) {
        Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, value)
    }

    @Test
    @Config(qualifiers = "da-rDK")
    fun danishRegionShowsTheDayBeforeTheMonthAndTheDanishTwentyFourHourTime() {
        setTwentyFourHourSetting("24")
        val settings = RegionalSettings.from(context)

        assertThat(settings.shownDate()).isEqualTo("15. dec. 2026")
        assertThat(settings.shownTime()).isEqualTo("18.30")
    }

    @Test
    @Config(qualifiers = "en-rUS")
    fun usRegionShowsTheMonthBeforeTheDayAndTwelveHourTime() {
        setTwentyFourHourSetting("12")
        val settings = RegionalSettings.from(context)

        assertThat(settings.shownDate()).isEqualTo("Dec 15, 2026")
        assertThat(settings.shownTime()).isEqualTo("6:30 PM")
    }

    @Test
    @Config(qualifiers = "en-rUS")
    fun twentyFourHourSettingOverridesTheRegionDefault() {
        setTwentyFourHourSetting("24")
        val settings = RegionalSettings.from(context)

        assertThat(settings.shownTime()).isEqualTo("18:30")
    }

    @Test
    @Config(qualifiers = "da-rDK")
    fun danishRegionStartsTheWeekOnMonday() {
        assertThat(RegionalSettings.from(context).firstDayOfWeek).isEqualTo(DayOfWeek.MONDAY)
    }

    @Test
    @Config(qualifiers = "en-rUS")
    fun usRegionStartsTheWeekOnSunday() {
        assertThat(RegionalSettings.from(context).firstDayOfWeek).isEqualTo(DayOfWeek.SUNDAY)
    }

    @Test
    @Config(qualifiers = "en-rUS")
    fun regionalPreferenceForMondayOverridesTheUsSunday() {
        val preferenceConfiguration =
            Configuration(context.resources.configuration).apply {
                setLocales(LocaleList(Locale.forLanguageTag("en-US-u-fw-mon")))
            }

        val settings = RegionalSettings.from(context.createConfigurationContext(preferenceConfiguration))

        assertThat(settings.firstDayOfWeek).isEqualTo(DayOfWeek.MONDAY)
    }
}
