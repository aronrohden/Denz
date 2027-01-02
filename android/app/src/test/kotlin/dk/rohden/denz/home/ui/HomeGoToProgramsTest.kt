package dk.rohden.denz.home.ui

import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dk.rohden.denz.R
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.navigation.planTab
import dk.rohden.denz.navigation.showPlanTab
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class HomeGoToProgramsTest {
    @get:Rule(order = 0)
    val data = MasterDataFixture()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    @Test
    fun goToProgramsSelectsTheProgramsTabOnceOnly() {
        rule.showApp(masterData = data)

        goToPrograms()

        rule.navigationItem(R.string.plan_title).assertIsSelected()
        rule.planTab(R.string.plan_tab_programs).assertIsSelected()

        rule.showPlanTab(R.string.plan_tab_calendar).performClick()
        rule.navigationItem(R.string.home_title).performClick()
        rule.navigationItem(R.string.plan_title).performClick()

        rule.planTab(R.string.plan_tab_calendar).assertIsSelected()
    }

    @Test
    fun goToProgramsLeavesAScreenThatPlanWasLeftOn() {
        data.seed()
        rule.showApp(masterData = data)
        rule.navigationItem(R.string.plan_title).performClick()
        rule.showPlanTab(R.string.plan_tab_exercises).performClick()
        rule.onNodeWithContentDescription(string(R.string.action_more_options)).performClick()
        rule.onNodeWithText(string(R.string.plan_manage_muscle_groups)).performClick()
        rule.navigationItem(R.string.home_title).performClick()

        goToPrograms()

        rule.planTab(R.string.plan_tab_programs).assertIsSelected()
    }

    private fun goToPrograms() {
        rule.waitUntil(WAIT_MILLIS) {
            rule
                .onAllNodes(hasText(string(R.string.home_empty_programs)))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        rule.onNodeWithText(string(R.string.home_empty_programs)).performClick()
        rule.waitForIdle()
    }

    private companion object {
        const val WAIT_MILLIS = 5_000L
    }
}
