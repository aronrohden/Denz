package dk.rohden.denz

import android.content.res.Configuration
import android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
import android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.testing.SystemNightModeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val THEME_SWITCH_TIMEOUT_MILLIS = 5_000L

@RunWith(AndroidJUnit4::class)
class SystemBarIconContrastTest {
    @get:Rule(order = 0)
    val nightMode = SystemNightModeRule()

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun inTheLightThemeStatusAndNavigationBarIconsAreDark() {
        showSystemTheme(dark = false)

        assertThat(barIconStyle()).isEqualTo(BarIconStyle(darkStatusBarIcons = true, darkNavigationBarIcons = true))
    }

    @Test
    fun inTheDarkThemeStatusAndNavigationBarIconsAreLight() {
        showSystemTheme(dark = true)

        assertThat(barIconStyle()).isEqualTo(BarIconStyle(darkStatusBarIcons = false, darkNavigationBarIcons = false))
    }

    private fun showSystemTheme(dark: Boolean) {
        nightMode.setDarkTheme(dark)
        rule.waitUntil(THEME_SWITCH_TIMEOUT_MILLIS) { rule.activity.isInDarkTheme() == dark }
        rule.waitForIdle()
    }

    private fun barIconStyle(): BarIconStyle =
        rule.runOnIdle {
            val appearance =
                rule.activity.window.insetsController!!
                    .systemBarsAppearance
            BarIconStyle(
                darkStatusBarIcons = appearance and APPEARANCE_LIGHT_STATUS_BARS != 0,
                darkNavigationBarIcons = appearance and APPEARANCE_LIGHT_NAVIGATION_BARS != 0,
            )
        }

    private fun MainActivity.isInDarkTheme(): Boolean =
        resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    private data class BarIconStyle(
        val darkStatusBarIcons: Boolean,
        val darkNavigationBarIcons: Boolean,
    )
}
