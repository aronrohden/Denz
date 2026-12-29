package dk.rohden.denz.exercises.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dk.rohden.denz.R
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.navigation.openPlanExercises
import dk.rohden.denz.testing.FIRST_DEFAULT_EXERCISE
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val TIMEOUT_MILLIS = 10_000L

/** The Exercises tab of a fresh install, offline and signed out. */
@RunWith(RobolectricTestRunner::class)
class DefaultContentScreensTest {
    @get:Rule(order = 1)
    val rule = createComposeRule()

    @get:Rule(order = 0)
    val data = MasterDataFixture()

    private fun openExercises() {
        rule.showApp(masterData = data)
        rule.openPlanExercises()
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule
                .onAllNodes(hasSetTextAction() and hasText(string(R.string.exercise_search_label)))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        rule.waitForIdle()
    }

    private fun assertNothingSaysEmptyOrBusy() {
        rule.onNodeWithText(string(R.string.exercise_no_matches)).assertDoesNotExist()
        rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).assertCountEquals(0)
    }

    @Test
    fun beforeTheFirstImportNoEmptyMessageAndNoSpinnerIsShown() {
        openExercises()

        assertNothingSaysEmptyOrBusy()
        rule.onNodeWithContentDescription(FIRST_DEFAULT_EXERCISE).assertDoesNotExist()
    }

    @Test
    fun theListFillsInAsTheDefaultContentArrives() {
        openExercises()

        data.importer().start()

        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.onAllNodes(hasContentDescription(FIRST_DEFAULT_EXERCISE)).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag(EXERCISES_LIST_TAG).assertIsDisplayed()
        assertNothingSaysEmptyOrBusy()
    }
}
