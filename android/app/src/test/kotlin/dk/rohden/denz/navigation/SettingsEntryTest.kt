package dk.rohden.denz.navigation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.testing.screenTitle
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SettingsEntryTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun tappingTheGearOnProfileOpensSettingsWithProfileStillSelected() {
        rule.showApp()
        rule.navigationItem(R.string.profile_title).performClick()

        rule.onNodeWithContentDescription(string(R.string.action_settings)).performClick()

        rule.screenTitle(R.string.settings_title).assertIsDisplayed()
        rule.navigationItem(R.string.profile_title).assertIsSelected()
    }

    @Test
    fun theUpActionOnSettingsReturnsToProfile() {
        rule.showApp()
        rule.navigationItem(R.string.profile_title).performClick()
        rule.onNodeWithContentDescription(string(R.string.action_settings)).performClick()

        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).performClick()

        rule.screenTitle(R.string.profile_title).assertIsDisplayed()
        rule.screenTitle(R.string.settings_title).assertDoesNotExist()
    }

    @Test
    fun doubleTappingTheGearLeavesOneSettingsEntryAndBackReturnsToProfile() {
        rule.mainClock.autoAdvance = false
        val app = rule.showApp()
        rule.navigationItem(R.string.profile_title).performClick()
        rule.mainClock.advanceTimeBy(SETTLE_MILLIS)

        rule.onNodeWithContentDescription(string(R.string.action_settings)).performClick()
        rule.onNodeWithContentDescription(string(R.string.action_settings)).performClick()
        rule.mainClock.advanceTimeBy(SETTLE_MILLIS)

        rule.runOnIdle {
            assertThat(app.navController.countInBackStack<SettingsRoute>()).isEqualTo(1)
            app.backDispatcher.onBackPressed()
        }
        rule.mainClock.advanceTimeBy(SETTLE_MILLIS)
        rule.screenTitle(R.string.profile_title).assertIsDisplayed()
        rule.screenTitle(R.string.settings_title).assertDoesNotExist()
    }

    @Test
    fun homeAndPlanTopBarsHaveNoSettingsGear() {
        rule.showApp()

        listOf(R.string.home_title, R.string.plan_title).forEach { label ->
            rule.navigationItem(label).performClick()

            rule.screenTitle(label).assertIsDisplayed()
            rule.onNodeWithContentDescription(string(R.string.action_settings)).assertDoesNotExist()
        }
    }

    @Test
    fun longPressingTheGearShowsASettingsTooltip() {
        rule.showApp()
        rule.navigationItem(R.string.profile_title).performClick()
        rule.onNodeWithText(string(R.string.action_settings)).assertDoesNotExist()

        rule.onNodeWithContentDescription(string(R.string.action_settings)).performTouchInput { longClick() }

        rule.onNodeWithText(string(R.string.action_settings)).assertIsDisplayed()
    }
}

private const val SETTLE_MILLIS = 1_000L
