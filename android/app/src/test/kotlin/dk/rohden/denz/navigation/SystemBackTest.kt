package dk.rohden.denz.navigation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import dk.rohden.denz.R
import dk.rohden.denz.testing.AppHandles
import dk.rohden.denz.testing.screenTitle
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SystemBackTest {
    @get:Rule
    val rule = createComposeRule()

    private fun AppHandles.pressBack() = rule.runOnIdle { backDispatcher.onBackPressed() }

    @Test
    fun backFromSettingsReturnsToProfile() {
        val app = rule.showApp()
        rule.navigationItem(R.string.profile_title).performClick()
        rule.onNodeWithContentDescription(string(R.string.action_settings)).performClick()

        app.pressBack()

        rule.screenTitle(R.string.profile_title).assertIsDisplayed()
        rule.screenTitle(R.string.settings_title).assertDoesNotExist()
    }

    @Test
    fun backFromPlanRootReturnsToHomeSelected() {
        val app = rule.showApp()
        rule.navigationItem(R.string.plan_title).performClick()

        app.pressBack()

        rule.screenTitle(R.string.home_title).assertIsDisplayed()
        rule.navigationItem(R.string.home_title).assertIsSelected()
    }

    @Test
    fun backFromHomeRootIsLeftToThePlatform() {
        val app = rule.showApp()

        rule.runOnIdle { assertThat(app.backDispatcher.hasEnabledCallbacks()).isFalse() }
    }

    @Test
    fun backFromHomeAfterVisitingPlanIsLeftToThePlatformWithOneHomeEntry() {
        val app = rule.showApp()
        rule.navigationItem(R.string.plan_title).performClick()
        rule.navigationItem(R.string.home_title).performClick()

        rule.runOnIdle {
            assertThat(app.navController.countInBackStack<HomeRoute>()).isEqualTo(1)
            assertThat(app.backDispatcher.hasEnabledCallbacks()).isFalse()
        }
    }

    @Test
    fun backFromProfileRootAfterVisitingPlanGoesToHome() {
        val app = rule.showApp()
        rule.navigationItem(R.string.plan_title).performClick()
        rule.navigationItem(R.string.profile_title).performClick()

        app.pressBack()

        rule.screenTitle(R.string.home_title).assertIsDisplayed()
        rule.navigationItem(R.string.home_title).assertIsSelected()
    }
}
