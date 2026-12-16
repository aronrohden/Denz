package dk.rohden.denz.designsystem.theme

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import assertk.assertThat
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class SystemBarStyleTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    @Config(qualifiers = "notnight")
    fun systemBarIconsAreDarkOnTheLightScheme() {
        rule.setContent { DenzTheme {} }
        rule.waitForIdle()

        assertThat(barController().isAppearanceLightStatusBars).isTrue()
        assertThat(barController().isAppearanceLightNavigationBars).isTrue()
    }

    @Test
    @Config(qualifiers = "notnight")
    fun systemBarIconsTurnLightWhenSystemDarkThemeTurnsOn() {
        var systemDark by mutableStateOf(false)
        rule.setContent {
            val configuration = Configuration(LocalConfiguration.current)
            configuration.uiMode =
                (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                if (systemDark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            CompositionLocalProvider(LocalConfiguration provides configuration) { DenzTheme {} }
        }
        rule.waitForIdle()

        systemDark = true
        rule.waitForIdle()

        assertThat(barController().isAppearanceLightStatusBars).isFalse()
        assertThat(barController().isAppearanceLightNavigationBars).isFalse()
    }

    private fun barController(): WindowInsetsControllerCompat =
        WindowCompat.getInsetsController(rule.activity.window, rule.activity.window.decorView)
}
