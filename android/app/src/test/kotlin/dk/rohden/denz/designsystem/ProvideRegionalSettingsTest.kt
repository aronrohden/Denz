package dk.rohden.denz.designsystem

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEqualTo
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS")
class ProvideRegionalSettingsTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var provided: RegionalSettings
    private val originalZone = TimeZone.getDefault()

    @After
    fun restoreZone() = TimeZone.setDefault(originalZone)

    private fun setTwentyFourHourSetting(value: String) {
        Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, value)
    }

    private fun showProvidedSettings() {
        rule.setContent { ProvideRegionalSettings { provided = LocalRegionalSettings.current } }
    }

    @Test
    fun settingsChangedWhileAwayAreProvidedAfterTheActivityResumes() {
        setTwentyFourHourSetting("12")
        showProvidedSettings()
        assertThat(provided.timePattern).isEqualTo("h:mm a")

        rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        setTwentyFourHourSetting("24")
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitForIdle()

        assertThat(provided.timePattern).isEqualTo("HH:mm")
    }

    @Test
    fun aZoneChangeWhileResumedIsProvided() {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Copenhagen"))
        showProvidedSettings()
        assertThat(provided.zone).isEqualTo(ZoneId.of("Europe/Copenhagen"))

        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"))
        context.sendBroadcast(Intent(Intent.ACTION_TIMEZONE_CHANGED).setPackage(context.packageName))
        rule.waitForIdle()

        assertThat(provided.zone).isEqualTo(ZoneId.of("Asia/Tokyo"))
    }
}
