package dk.rohden.denz.navigation

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isGreaterThanOrEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DENZ_TAB_ROW_TAG
import dk.rohden.denz.exercises.ui.EXERCISES_LIST_TAG
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

private val TABS =
    listOf(
        R.string.plan_tab_calendar,
        R.string.plan_tab_programs,
        R.string.plan_tab_exercises,
        R.string.plan_tab_gyms,
    )

@RunWith(RobolectricTestRunner::class)
class PlanTabsTest {
    @get:Rule
    val rule = createComposeRule()

    private fun openPlan() = rule.navigationItem(R.string.plan_title).performClick()

    @Test
    fun planShowsItsTabsInOrderAndOpensOnExercises() {
        rule.showApp()
        openPlan()

        val lefts =
            TABS.map {
                rule
                    .planTab(it)
                    .assertIsDisplayed()
                    .fetchSemanticsNode()
                    .boundsInRoot.left
            }
        assertThat(lefts).isEqualTo(lefts.sorted())
        rule.planTab(R.string.plan_tab_exercises).assertIsSelected()
        rule.onNodeWithTag(EXERCISES_LIST_TAG).assertIsDisplayed()
    }

    @Test
    fun theOtherTabsSayThatTheyArriveLaterAndHaveNoMenu() {
        rule.showApp()
        openPlan()

        listOf(
            R.string.plan_tab_calendar to R.string.plan_calendar_placeholder,
            R.string.plan_tab_programs to R.string.plan_programs_placeholder,
            R.string.plan_tab_gyms to R.string.plan_gyms_placeholder,
        ).forEach { (tab, notice) ->
            rule.planTab(tab).performClick()

            rule.planTab(tab).assertIsSelected()
            rule.onNodeWithText(string(notice)).assertIsDisplayed()
            rule.onNodeWithContentDescription(string(R.string.action_more_options)).assertDoesNotExist()
        }
    }

    @Test
    fun theSelectedTabIsKeptAcrossDestinationsAndProcessDeath() {
        val restoration = StateRestorationTester(rule)
        rule.showApp(restoration::setContent)
        openPlan()
        rule.planTab(R.string.plan_tab_programs).performClick()

        rule.navigationItem(R.string.home_title).performClick()
        openPlan()
        rule.planTab(R.string.plan_tab_programs).assertIsSelected()

        restoration.emulateSavedInstanceStateRestore()

        rule.planTab(R.string.plan_tab_programs).assertIsSelected()
        rule.planTab(R.string.plan_tab_exercises).assertIsNotSelected()
        rule.onNodeWithText(string(R.string.plan_programs_placeholder)).assertIsDisplayed()
    }

    @Test
    fun atTwiceTheFontSizeEveryTabIsReadableAndReachable() {
        RuntimeEnvironment.setFontScale(2f)
        rule.showApp()
        openPlan()
        TABS.forEach {
            rule
                .showPlanTab(it)
                .assertIsDisplayed()
                .performClick()
                .assertIsSelected()
            val layouts = mutableListOf<TextLayoutResult>()
            rule
                .onNodeWithText(string(it), useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { read -> read(layouts) }
            val layout = layouts.single()
            // The whole label is laid out: nothing is cut off or replaced by an ellipsis.
            assertThat(layout.size.width.toFloat(), name = string(it))
                .isGreaterThanOrEqualTo(layout.multiParagraph.maxIntrinsicWidth)
            assertThat(layout.didOverflowHeight, name = string(it)).isFalse()
            assertThat(layout.isLineEllipsized(0), name = string(it)).isFalse()
        }
    }

    @Test
    fun aScreenReaderSeesTabsInOneGroupWithTheirSelectedState() {
        rule.showApp()
        openPlan()

        // Screen readers announce a tab's position from its place in a selectable group.
        val isTab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        val tabsInTheGroup =
            rule.onAllNodes(
                isTab and hasAnyAncestor(hasTestTag(DENZ_TAB_ROW_TAG)) and
                    hasAnyAncestor(SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup)),
            )
        assertThat(tabsInTheGroup.fetchSemanticsNodes().size).isEqualTo(TABS.size)
        rule.planTab(R.string.plan_tab_exercises).assert(isTab).assertIsSelected()
        rule.planTab(R.string.plan_tab_gyms).assert(isTab).assertIsNotSelected()
    }
}
