package dk.rohden.denz.navigation

import android.content.res.Configuration
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.core.view.WindowCompat
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isSameInstanceAs
import assertk.assertions.isTrue
import dk.rohden.denz.MainActivity
import dk.rohden.denz.R
import dk.rohden.denz.testing.BRAND_DARK_SURFACE
import dk.rohden.denz.testing.renderedRootColor
import dk.rohden.denz.testing.screenTitle
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class ThemeSwitchWithoutRestartTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    private fun ActivityController<MainActivity>.switchToNightMode() {
        val night = Configuration(get().resources.configuration)
        night.uiMode = (night.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
        configurationChange(night)
        rule.waitForIdle()
    }

    @Test
    @Config(qualifiers = "notnight")
    fun switchingToTheDarkThemeWhileRunningKeepsTheSameActivityAndItsState() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        rule.navigationItem(R.string.profile_title).performClick()
        rule.onNodeWithContentDescription(string(R.string.action_settings)).performClick()
        val barController = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        assertThat(barController.isAppearanceLightStatusBars).isTrue()

        controller.switchToNightMode()

        assertThat(controller.get()).isSameInstanceAs(activity)
        rule.screenTitle(R.string.settings_title).assertIsDisplayed()
        rule.navigationItem(R.string.profile_title).assertIsSelected()
        assertThat(rule.renderedRootColor()).isEqualTo(BRAND_DARK_SURFACE)
        assertThat(barController.isAppearanceLightStatusBars).isFalse()
        assertThat(barController.isAppearanceLightNavigationBars).isFalse()
    }
}
