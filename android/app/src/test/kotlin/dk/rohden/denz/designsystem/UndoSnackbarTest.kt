package dk.rohden.denz.designsystem

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isLessThanOrEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.theme.DenzTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class UndoSnackbarTest {
    @get:Rule
    val rule = createComposeRule()

    private val prompt = mutableStateOf<UndoPrompt?>(null)

    @Test
    fun theSnackbarAppearsAboveThePinnedActionAreaWithoutCoveringIt() {
        showScreen()

        rule.runOnUiThread { prompt.value = UndoPrompt(1, R.string.home_row_removed, "3") }

        rule.onNodeWithText("Removed sample row 3").assertIsDisplayed()
        rule.onNodeWithText("Undo").assertIsDisplayed()
        val snackbarBottom =
            rule
                .onNodeWithText("Removed sample row 3")
                .fetchSemanticsNode()
                .boundsInRoot.bottom
        val pinnedTop =
            rule
                .onNodeWithTag(PINNED)
                .fetchSemanticsNode()
                .boundsInRoot.top
        assertThat(snackbarBottom).isLessThanOrEqualTo(pinnedTop)
    }

    @Test
    fun tappingUndoReportsTheUndoForThatPromptWithoutReportingADismissal() {
        val undone = mutableListOf<Long>()
        val dismissed = mutableListOf<Long>()
        showScreen(onUndo = { undone += it }, onDismiss = { dismissed += it })
        rule.runOnUiThread { prompt.value = UndoPrompt(7, R.string.home_row_removed, "3") }

        rule.onNodeWithText("Undo").performClick()
        rule.waitForIdle()

        assertThat(undone).containsExactly(7L)
        assertThat(dismissed).isEmpty()
    }

    @Test
    fun theSnackbarDisappearsAfterAboutTenSecondsAndTheActionIsReportedAsKept() {
        val undone = mutableListOf<Long>()
        val dismissed = mutableListOf<Long>()
        showScreen(onUndo = { undone += it }, onDismiss = { dismissed += it })
        rule.runOnUiThread { prompt.value = UndoPrompt(4, R.string.home_row_removed, "3") }
        rule.onNodeWithText("Removed sample row 3").assertIsDisplayed()
        rule.mainClock.autoAdvance = false

        rule.mainClock.advanceTimeBy(NEARLY_TEN_SECONDS_MILLIS)
        rule.onNodeWithText("Removed sample row 3").assertIsDisplayed()

        rule.mainClock.advanceTimeBy(PAST_TEN_SECONDS_MILLIS)
        rule.onNodeWithText("Removed sample row 3").assertDoesNotExist()
        assertThat(dismissed).containsExactly(4L)
        assertThat(undone).isEmpty()
    }

    @Test
    fun aSecondPromptReplacesTheFirstSnackbarWithoutUndoingTheFirstAction() {
        val undone = mutableListOf<Long>()
        showScreen(onUndo = { undone += it })
        rule.runOnUiThread { prompt.value = UndoPrompt(1, R.string.home_row_removed, "3") }
        rule.onNodeWithText("Removed sample row 3").assertIsDisplayed()

        rule.runOnUiThread { prompt.value = UndoPrompt(2, R.string.home_row_removed, "5") }
        rule.waitForIdle()

        rule.onNodeWithText("Removed sample row 5").assertIsDisplayed()
        rule.onNodeWithText("Removed sample row 3").assertDoesNotExist()
        assertThat(undone).isEmpty()
    }

    private fun showScreen(
        onUndo: (Long) -> Unit = {},
        onDismiss: (Long) -> Unit = {},
    ) {
        rule.setContent {
            DenzTheme {
                DenzScaffold(
                    title = "Screen",
                    pinnedActions = {
                        PinnedActionBar(
                            Modifier.testTag(PINNED),
                        ) { Button(onClick = {}) { Text("Add") } }
                    },
                    undoPrompt = prompt.value,
                    onUndo = onUndo,
                    onUndoPromptDismiss = onDismiss,
                ) { Text("Content") }
            }
        }
    }

    private companion object {
        const val PINNED = "pinned"
        const val NEARLY_TEN_SECONDS_MILLIS = 9_000L
        const val PAST_TEN_SECONDS_MILLIS = 1_000L
    }
}
