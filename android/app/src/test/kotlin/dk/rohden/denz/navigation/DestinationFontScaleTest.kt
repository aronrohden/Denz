package dk.rohden.denz.navigation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import dk.rohden.denz.R
import dk.rohden.denz.profile.ui.PROFILE_CONTENT_TAG
import dk.rohden.denz.settings.ui.SETTINGS_CONTENT_TAG
import dk.rohden.denz.testing.FontScaleCase
import dk.rohden.denz.testing.LONG_AGENDA_ROWS
import dk.rohden.denz.testing.LongAgenda
import dk.rohden.denz.testing.agendaSession
import dk.rohden.denz.testing.screenTitle
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

@RunWith(ParameterizedRobolectricTestRunner::class)
class DestinationFontScaleTest(
    private val case: FontScaleCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun planKeepsItsTitleNavigationAndLastRowReachable() {
        rule.showApp(calendarSource = LongAgenda)
        rule.navigationItem(R.string.plan_title).performClick()

        rule.assertTitleAndNavigationReachable(R.string.plan_title)
        rule.showPlanTab(R.string.plan_tab_calendar).performClick()
        rule.assertLastAgendaRowScrollsIntoView()
    }

    @Test
    fun profileKeepsTheSettingsGearReachableAndStaysSelectedAfterOpeningSettings() {
        rule.showApp()
        rule.navigationItem(R.string.profile_title).performClick()

        rule.assertTitleAndNavigationReachable(R.string.profile_title)
        rule.onNodeWithTag(PROFILE_CONTENT_TAG).performScrollToIndex(LAST_PROFILE_ITEM)
        rule.onNodeWithText("Export and backup options will appear here").assertIsDisplayed()
        rule.onNodeWithContentDescription(string(R.string.action_settings)).assertIsDisplayed().performClick()

        rule.screenTitle(R.string.settings_title).assertIsDisplayed()
        rule.navigationItem(R.string.profile_title).assertIsSelected()
    }

    @Test
    fun settingsKeepsItsTitleUpActionNavigationAndLastRowReachable() {
        rule.showApp()
        rule.navigationItem(R.string.profile_title).performClick()
        rule.onNodeWithContentDescription(string(R.string.action_settings)).performClick()

        rule.assertTitleAndNavigationReachable(R.string.settings_title)
        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).assertIsDisplayed()
        rule.onNodeWithTag(SETTINGS_CONTENT_TAG).performScrollToIndex(ABOUT_SECTION_ITEM_INDEX)
        rule.onNodeWithText("About").assertIsDisplayed()
    }

    private fun ComposeTestRule.assertTitleAndNavigationReachable(title: Int) {
        screenTitle(title).assertIsDisplayed()
        TopLevelDestination.entries.forEach { navigationItem(it.label).assertIsDisplayed() }
    }

    private fun ComposeTestRule.assertLastAgendaRowScrollsIntoView() {
        onNode(hasScrollToIndexAction()).performScrollToIndex(LONG_AGENDA_ROWS - 1)
        onNodeWithText(agendaSession(LONG_AGENDA_ROWS / 2)).assertIsDisplayed()
    }

    companion object {
        private const val ABOUT_SECTION_ITEM_INDEX = 26
        private const val LAST_PROFILE_ITEM = 4

        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<FontScaleCase> = FontScaleCase.all
    }
}
