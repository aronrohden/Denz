package dk.rohden.denz.home.ui

import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToIndex
import assertk.assertThat
import assertk.assertions.isGreaterThanOrEqualTo
import assertk.assertions.isLessThanOrEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.navigation.TopLevelDestination
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.testing.FontScaleCase
import dk.rohden.denz.testing.screenTitle
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

@RunWith(ParameterizedRobolectricTestRunner::class)
class HomeFontScaleTest(
    private val case: FontScaleCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun theTitleNavigationTopBarActionsAndPinnedActionStayReachable() {
        rule.showApp()

        rule.screenTitle(R.string.home_title).assertIsDisplayed()
        TopLevelDestination.entries.forEach { rule.navigationItem(it.label).assertIsDisplayed() }
        listOf("Search", "Sort", "More options").forEach { rule.onNodeWithContentDescription(it).assertIsDisplayed() }
        val pinnedAction = rule.onNodeWithText(string(R.string.home_restore_rows)).assertIsDisplayed()
        assertThat(pinnedAction.bounds().left).isGreaterThanOrEqualTo(0f)
        assertThat(pinnedAction.bounds().right).isLessThanOrEqualTo(rule.onRoot().bounds().right)
        assertThat(pinnedAction.bounds().bottom).isLessThanOrEqualTo(rule.onRoot().bounds().bottom)
    }

    @Test
    fun theContentStaysScrollableToItsLastRowAboveThePinnedAction() {
        rule.showApp()

        rule.onNode(hasScrollAction()).performScrollToIndex(HomeUiState().rows.size)

        val lastRow = rule.onNodeWithText(string(R.string.home_sample_row, HomeUiState().rows.size)).assertIsDisplayed()
        val pinnedAction = rule.onNodeWithText(string(R.string.home_restore_rows)).assertIsDisplayed()
        assertThat(lastRow.bounds().bottom).isLessThanOrEqualTo(pinnedAction.bounds().top)
    }

    private fun SemanticsNodeInteraction.bounds() = fetchSemanticsNode().boundsInRoot

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<FontScaleCase> = FontScaleCase.all
    }
}
