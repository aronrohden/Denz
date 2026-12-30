package dk.rohden.denz.navigation

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertAll
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.testing.LONG_AGENDA_ROWS
import dk.rohden.denz.testing.LongAgenda
import dk.rohden.denz.testing.agendaSession
import dk.rohden.denz.testing.screenTitle
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TopLevelNavigationTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun navigationShowsHomePlanProfileInOrderWithTheCurrentDestinationSelected() {
        rule.showApp()

        val items = rule.navigationItems()
        items.assertCountEquals(3)
        items[0].assertTextEquals(string(R.string.home_title))
        items[1].assertTextEquals(string(R.string.plan_title))
        items[2].assertTextEquals(string(R.string.profile_title))
        items[0].assertIsSelected()
        items[1].assertIsNotSelected()
        items[2].assertIsNotSelected()
    }

    @Test
    fun selectingPlanFromHomeShowsThePlanScreenAndSelectsItsItem() {
        rule.showApp()

        rule.navigationItem(R.string.plan_title).performClick()

        rule.screenTitle(R.string.plan_title).assertIsDisplayed()
        rule.navigationItem(R.string.plan_title).assertIsSelected()
        rule.navigationItem(R.string.home_title).assertIsNotSelected()
    }

    @Test
    fun reselectingProfileClosesSettingsAndShowsTheProfileScreen() {
        val navController = rule.showApp().navController
        rule.navigationItem(R.string.profile_title).performClick()
        rule.runOnIdle { navController.navigate(SettingsRoute) }
        rule.screenTitle(R.string.settings_title).assertIsDisplayed()
        rule.navigationItem(R.string.profile_title).assertIsSelected()

        rule.navigationItem(R.string.profile_title).performClick()

        rule.screenTitle(R.string.profile_title).assertIsDisplayed()
        rule.screenTitle(R.string.settings_title).assertDoesNotExist()
        rule.runOnIdle { assertThat(navController.countInBackStack<SettingsRoute>()).isEqualTo(0) }
    }

    @Test
    fun rapidTapsOnPlanProfilePlanEndOnPlanWithASinglePlanScreenInTheBackStack() {
        val navController = rule.showApp().navController

        rule.mainClock.autoAdvance = false
        rule.navigationItem(R.string.plan_title).performClick()
        rule.navigationItem(R.string.profile_title).performClick()
        rule.navigationItem(R.string.plan_title).performClick()
        rule.mainClock.autoAdvance = true

        rule.screenTitle(R.string.plan_title).assertIsDisplayed()
        rule.navigationItem(R.string.plan_title).assertIsSelected()
        rule.runOnIdle { assertThat(navController.countInBackStack<PlanRoute>()).isEqualTo(1) }
    }

    @Test
    fun navigationItemsAreAnnouncedAsTabsByTheirLabelAlone() {
        rule.showApp()

        rule.navigationItems().assertAll(
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and
                SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription),
        )
    }

    @Test
    fun planWithAScrollingCalendarShowsItsTitleAndScrollsIt() {
        rule.showApp(calendarSource = LongAgenda)

        rule.navigationItem(TopLevelDestination.Plan.label).performClick()

        rule.screenTitle(TopLevelDestination.Plan.label).assertIsDisplayed()
        rule.planTab(R.string.plan_tab_calendar).performClick()
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(LONG_AGENDA_ROWS - 1)
        rule.onNodeWithText(agendaSession(LONG_AGENDA_ROWS / 2)).assertIsDisplayed()
    }
}
