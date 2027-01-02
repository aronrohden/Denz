package dk.rohden.denz.progress.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThan
import assertk.assertions.isLessThan
import dk.rohden.denz.R
import dk.rohden.denz.screenshot.MatrixHost
import dk.rohden.denz.testing.allExercisesViewModel
import dk.rohden.denz.testing.barbellPress
import dk.rohden.denz.testing.history
import dk.rohden.denz.testing.inclinePress
import dk.rohden.denz.testing.risingSquat
import dk.rohden.denz.testing.squat
import dk.rohden.denz.testing.string
import dk.rohden.denz.testing.trained
import dk.rohden.denz.testing.trendData
import dk.rohden.denz.testing.trendViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
class AllExercisesScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val data = MutableStateFlow(history())
    private var left = 0

    private fun show() {
        val viewModel = allExercisesViewModel(data)
        val trends =
            listOf(barbellPress, inclinePress, squat).associate { exercise ->
                exercise.key to trendViewModel(MutableStateFlow(trendData(risingSquat(), name = exercise.name)))
            }
        rule.setContent {
            MatrixHost {
                AllExercisesRoute(viewModel, { trends.getValue(it) }, onNavigateUp = { left++ }, onOpenLog = {})
            }
        }
        rule.waitForIdle()
    }

    private fun row(name: String) = rule.onNode(hasText(name) and hasText("Last trained", substring = true))

    private fun trend() = rule.onNode(hasText("Latest: 92.5 kg"))

    private fun back() =
        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).performClick().also {
            rule.waitForIdle()
        }

    private fun search(text: String) {
        rule.onNode(hasSetTextAction()).performTextInput(text)
        rule.waitForIdle()
    }

    @Test
    fun theSearchFieldAndFiltersStayWhileTheListScrolls() {
        data.value = history(*Array(40) { trained("Movement $it") })
        show()
        val before =
            rule
                .onNode(hasSetTextAction())
                .fetchSemanticsNode()
                .positionInRoot.y

        rule.onNodeWithTag(ALL_EXERCISES_LIST_TAG).performTouchInput { swipeUp() }
        rule.onNodeWithTag(ALL_EXERCISES_LIST_TAG).performScrollToNode(hasText("Barbell Movement 39"))

        row("Barbell Movement 39").assertIsDisplayed()
        rule.onNode(hasSetTextAction()).assertIsDisplayed()
        assertThat(
            rule
                .onNode(hasSetTextAction())
                .fetchSemanticsNode()
                .positionInRoot.y,
        ).isLessThan(before + 1)
        rule.onNodeWithText(string(R.string.exercise_filter_muscle)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.exercise_filter_equipment)).assertIsDisplayed()
    }

    @Test
    fun aSearchThatMatchesNothingCanBeCleared() {
        show()
        search("zzz")

        rule.onNodeWithText(string(R.string.exercise_no_matches)).assertIsDisplayed()
        row(barbellPress.name!!).assertDoesNotExist()

        rule.onNodeWithText(string(R.string.exercise_no_matches_clear)).performClick()
        rule.waitForIdle()

        rule.onNodeWithText(string(R.string.exercise_no_matches)).assertDoesNotExist()
        row(barbellPress.name!!).assertIsDisplayed()
    }

    @Test
    fun aMuscleGroupIsPickedInItsSheetAndNarrowsTheList() {
        show()

        rule.onNodeWithText(string(R.string.exercise_filter_muscle)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Triceps").performClick()
        rule.waitForIdle()

        row(barbellPress.name!!).assertExists()
        row(inclinePress.name!!).assertDoesNotExist()
        row(squat.name!!).assertDoesNotExist()
    }

    @Test
    fun withoutAnyHistoryItSaysSo() {
        data.value = history(*emptyArray())
        show()

        rule.onNodeWithText(string(R.string.progress_trends_empty)).assertIsDisplayed()
    }

    @Test
    fun onAPhoneTheTrendIsItsOwnScreenAndBackReturnsToTheList() {
        show()
        search("press")

        row(barbellPress.name!!).performClick()
        rule.waitForIdle()

        trend().assertIsDisplayed()
        rule.onNode(hasSetTextAction()).assertDoesNotExist()
        rule.onNodeWithText(string(R.string.progress_all_exercises)).assertDoesNotExist()

        back()

        trend().assertDoesNotExist()
        row(barbellPress.name!!).assertIsDisplayed()
        rule.onNode(hasSetTextAction() and hasText("press")).assertIsDisplayed()
        assertThat(left).isEqualTo(0)
        back()
        assertThat(left).isEqualTo(1)
    }

    @Test
    @Config(qualifiers = "en-rUS-w1280dp-h800dp-xhdpi")
    fun onATabletTheListStaysBesideTheSelectedTrend() {
        show()
        rule.onNodeWithText(string(R.string.progress_select_exercise)).assertIsDisplayed()

        row(squat.name!!).performClick()
        rule.waitForIdle()

        row(squat.name!!).assertIsDisplayed().assertIsSelected()
        row(barbellPress.name!!).assertIsDisplayed()
        trend().assertIsDisplayed()
        val list = row(squat.name!!).fetchSemanticsNode().boundsInRoot
        assertThat(trend().fetchSemanticsNode().boundsInRoot.left).isGreaterThan(list.right)
        rule.onNode(hasSetTextAction()).assertIsDisplayed()
    }

    private fun holdsAtTwiceTheFontSize() {
        RuntimeEnvironment.setFontScale(2f)
        show()
        rule.onNode(hasSetTextAction()).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.exercise_filter_muscle)).assertIsDisplayed()
        rule.onNodeWithTag(ALL_EXERCISES_LIST_TAG).performScrollToNode(hasText(squat.name!!))
        row(squat.name!!).performClick()
        rule.waitForIdle()

        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Latest: 92.5 kg"))
        trend().assertIsDisplayed()
    }

    @Test
    fun everythingIsReachableAtTwiceTheFontSizeUpright() = holdsAtTwiceTheFontSize()

    @Test
    @Config(qualifiers = "en-rUS-w800dp-h363dp-xhdpi")
    fun everythingIsReachableAtTwiceTheFontSizeOnItsSide() = holdsAtTwiceTheFontSize()
}
