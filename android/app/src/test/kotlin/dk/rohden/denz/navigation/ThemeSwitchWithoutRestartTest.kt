package dk.rohden.denz.navigation

import android.content.res.Configuration
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.view.WindowCompat
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isSameInstanceAs
import assertk.assertions.isTrue
import dk.rohden.denz.DenzApplication
import dk.rohden.denz.MainActivity
import dk.rohden.denz.R
import dk.rohden.denz.data.device.ThemePreference
import dk.rohden.denz.settings.ui.SETTINGS_CONTENT_TAG
import dk.rohden.denz.testing.BRAND_DARK_SURFACE
import dk.rohden.denz.testing.renderedRootColor
import dk.rohden.denz.testing.screenTitle
import dk.rohden.denz.testing.string
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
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

    @After
    fun restoreSystemTheme() {
        val application = ApplicationProvider.getApplicationContext<DenzApplication>()
        runBlocking { application.devicePreferencesRepository.setTheme(ThemePreference.SYSTEM) }
        application.themeApplier.apply(ThemePreference.SYSTEM)
    }

    @Test
    @Config(qualifiers = "notnight")
    fun choosingDarkInSettingsChangesThePlatformModeAndRetainsTheScrolledSettingsPosition() {
        RuntimeEnvironment.setQualifiers("w411dp-h500dp-notnight")
        RuntimeEnvironment.setFontScale(2f)
        val application = ApplicationProvider.getApplicationContext<DenzApplication>()
        runBlocking { application.devicePreferencesRepository.setTheme(ThemePreference.LIGHT) }
        application.themeApplier.apply(ThemePreference.LIGHT)

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        rule.navigationItem(R.string.profile_title).performClick()
        rule.onNodeWithContentDescription(string(R.string.action_settings)).performClick()
        val barController = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        assertThat(barController.isAppearanceLightStatusBars).isTrue()
        assertThat(barController.isAppearanceLightNavigationBars).isTrue()
        assertThat(activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)
            .isEqualTo(Configuration.UI_MODE_NIGHT_NO)

        rule.onNodeWithText("Theme").performScrollTo()
        val settingsScrollOffset =
            rule
                .onNodeWithTag(SETTINGS_CONTENT_TAG)
                .fetchSemanticsNode()
                .config[SemanticsProperties.VerticalScrollAxisRange]
                .value()
        rule.onNodeWithContentDescription("Theme, Light, Change").performClick()
        rule.onNodeWithContentDescription("Theme, Dark").performClick()

        rule.waitUntil(5_000) { application.themeApplier.appliedTheme.value == ThemePreference.DARK }
        controller.switchToNightMode()

        assertThat(controller.get()).isSameInstanceAs(activity)
        assertThat(activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)
            .isEqualTo(Configuration.UI_MODE_NIGHT_YES)
        rule.screenTitle(R.string.settings_title).assertIsDisplayed()
        rule.navigationItem(R.string.profile_title).assertIsSelected()
        assertThat(rule.renderedRootColor()).isEqualTo(BRAND_DARK_SURFACE)
        assertThat(barController.isAppearanceLightStatusBars).isFalse()
        assertThat(barController.isAppearanceLightNavigationBars).isFalse()
        rule.onNodeWithText("Theme").assertIsDisplayed()
        val updatedScrollOffset =
            rule
                .onNodeWithTag(SETTINGS_CONTENT_TAG)
                .fetchSemanticsNode()
                .config[SemanticsProperties.VerticalScrollAxisRange]
                .value()
        assertThat(updatedScrollOffset).isEqualTo(settingsScrollOffset)
    }
}
