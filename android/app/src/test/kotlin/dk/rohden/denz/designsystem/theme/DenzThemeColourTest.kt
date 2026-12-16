package dk.rohden.denz.designsystem.theme

import android.content.res.Configuration
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThanOrEqualTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class DenzThemeColourTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    @Config(qualifiers = "notnight")
    fun lightSchemeIsAppliedWhenTheSystemThemeIsLight() {
        val shown = showTheme()

        assertThat(shown.background).isEqualTo(Color(0xFFEDF4F5))
        assertThat(shown.primary).isEqualTo(Color(0xFF606342))
    }

    @Test
    @Config(qualifiers = "night")
    fun darkSchemeIsAppliedWhenTheSystemThemeIsDark() {
        val shown = showTheme()

        assertThat(shown.background).isEqualTo(Color(0xFF1A1D12))
        assertThat(shown.primary).isEqualTo(Color(0xFFB8CDC0))
    }

    @Test
    @Config(qualifiers = "notnight")
    fun screenRedrawsInTheDarkSchemeWhenSystemDarkThemeTurnsOnAndKeepsItsState() {
        var systemDark by mutableStateOf(false)
        lateinit var scheme: ColorScheme
        rule.setContent {
            val configuration = LocalConfiguration.current
            val systemConfiguration =
                Configuration(configuration).apply {
                    uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                        if (systemDark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
                }
            CompositionLocalProvider(LocalConfiguration provides systemConfiguration) {
                DenzTheme {
                    scheme = MaterialTheme.colorScheme
                    var taps by remember { mutableIntStateOf(0) }
                    Text("taps $taps", modifier = Modifier.testTag("counter").clickable { taps++ })
                }
            }
        }
        rule.onNodeWithTag("counter").performClick()
        assertThat(scheme.background).isEqualTo(Color(0xFFEDF4F5))

        systemDark = true
        rule.waitForIdle()

        assertThat(scheme.background).isEqualTo(Color(0xFF1A1D12))
        rule.onNodeWithTag("counter").assertTextEquals("taps 1")
    }

    @Test
    fun headlineIsShownInFrauncesAndBodyInInter() {
        lateinit var typography: Typography
        rule.setContent { DenzTheme { typography = MaterialTheme.typography } }
        rule.waitForIdle()

        assertThat(typography.headlineMedium).isEqualTo(DenzTypography.headlineMedium)
        assertThat(typography.bodyLarge).isEqualTo(DenzTypography.bodyLarge)
    }

    private fun showTheme(): ColorScheme {
        lateinit var scheme: ColorScheme
        rule.setContent { DenzTheme { scheme = MaterialTheme.colorScheme } }
        rule.waitForIdle()
        return scheme
    }
}
