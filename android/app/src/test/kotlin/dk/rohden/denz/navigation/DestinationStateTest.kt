package dk.rohden.denz.navigation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import dk.rohden.denz.R
import dk.rohden.denz.testing.LongAgenda
import dk.rohden.denz.testing.SCROLLED_ROW
import dk.rohden.denz.testing.agendaSession
import dk.rohden.denz.testing.screenTitle
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DestinationStateTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun planKeepsItsScrollPositionAcrossSwitchingToHomeAndBack() {
        rule.showApp(calendarSource = LongAgenda)
        rule.navigationItem(R.string.plan_title).performClick()
        rule.planTab(R.string.plan_tab_calendar).performClick()
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(SCROLLED_ROW)
        rule.waitForIdle()

        rule.navigationItem(R.string.home_title).performClick()
        rule.navigationItem(R.string.plan_title).performClick()

        rule.onNodeWithText(agendaSession(SCROLLED_ROW / 2 + 1)).assertIsDisplayed()
        rule.onNodeWithText(agendaSession(1)).assertDoesNotExist()
    }

    @Test
    fun profileStillShowsSettingsAfterSwitchingToHomeAndBack() {
        rule.showApp()
        rule.navigationItem(R.string.profile_title).performClick()
        rule.onNodeWithContentDescription(string(R.string.action_settings)).performClick()

        rule.navigationItem(R.string.home_title).performClick()
        rule.navigationItem(R.string.profile_title).performClick()

        rule.screenTitle(R.string.settings_title).assertIsDisplayed()
    }

    @Test
    fun processDeathRestoresSettingsOnProfileAndBackReturnsToProfile() {
        val restoration = StateRestorationTester(rule)
        val app = rule.showApp(restoration::setContent)
        rule.navigationItem(R.string.profile_title).performClick()
        rule.onNodeWithContentDescription(string(R.string.action_settings)).performClick()

        restoration.emulateSavedInstanceStateRestore()

        rule.screenTitle(R.string.settings_title).assertIsDisplayed()
        rule.navigationItem(R.string.profile_title).assertIsSelected()
        rule.runOnIdle { app.backDispatcher.onBackPressed() }
        rule.screenTitle(R.string.profile_title).assertIsDisplayed()
    }

    @Test
    fun processDeathRestoresPlansScrollPosition() {
        val restoration = StateRestorationTester(rule)
        rule.showApp(restoration::setContent, calendarSource = LongAgenda)
        rule.navigationItem(R.string.plan_title).performClick()
        rule.planTab(R.string.plan_tab_calendar).performClick()
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(SCROLLED_ROW)
        rule.waitForIdle()

        restoration.emulateSavedInstanceStateRestore()

        rule.navigationItem(R.string.plan_title).assertIsSelected()
        rule.onNodeWithText(agendaSession(SCROLLED_ROW / 2 + 1)).assertIsDisplayed()
        rule.onNodeWithText(agendaSession(1)).assertDoesNotExist()
    }
}
