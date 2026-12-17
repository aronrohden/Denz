package dk.rohden.denz.home.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.testing.screenTitle
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class HomeScreenTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun removingASampleRowMakesItDisappearAndShowsAnUndoSnackbar() {
        rule.setContent { DenzTheme { HomeRoute() } }
        rule.onNodeWithText("Sample row 3").assertIsDisplayed()

        rule.onNodeWithContentDescription("Remove sample row 3").performClick()

        rule.onNodeWithText("Sample row 3").assertDoesNotExist()
        rule.onNodeWithText("Removed sample row 3").assertIsDisplayed()
        rule.onNodeWithText("Undo").assertIsDisplayed()
    }

    @Test
    fun homeShowsItsTitleAndSampleRowsThatScrollToTheLastOne() {
        rule.setContent { DenzTheme { HomeRoute() } }

        rule.screenTitle(R.string.home_title).assertIsDisplayed()
        rule.onNode(hasScrollAction()).performScrollToIndex(HomeUiState().rows.size)

        rule.onNodeWithText("Sample row ${HomeUiState().rows.size}").assertIsDisplayed()
    }

    @Test
    fun theListSpansTheFullWidthSoDraggingBesideTheTextStillScrolls() {
        rule.setContent { DenzTheme { HomeRoute() } }

        val list = rule.onNode(hasScrollAction()).fetchSemanticsNode().boundsInRoot
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot

        assertThat(list.width).isEqualTo(root.width)
    }

    @Test
    fun tappingUndoBringsTheRemovedRowBackInItsExactPosition() {
        rule.setContent { DenzTheme { HomeRoute() } }
        val originalTop =
            rule
                .onNodeWithText("Sample row 3")
                .fetchSemanticsNode()
                .boundsInRoot.top
        rule.onNodeWithContentDescription("Remove sample row 3").performClick()
        rule.onNodeWithText("Sample row 3").assertDoesNotExist()

        rule.onNodeWithText("Undo").performClick()
        rule.waitForIdle()

        assertThat(
            rule
                .onNodeWithText("Sample row 3")
                .fetchSemanticsNode()
                .boundsInRoot.top,
        ).isEqualTo(originalTop)
        rule.onNodeWithText("Removed sample row 3").assertDoesNotExist()
    }

    @Test
    fun tappingAPersonalRecordPillOnARowOpensARichTooltipWithItsReasonAndAction() {
        rule.setContent { DenzTheme { HomeRoute() } }

        rule.onNodeWithContentDescription("Personal record, sample row 1").performClick()

        rule.onNodeWithText("A sample personal record").assertIsDisplayed()
        rule.onNodeWithText("View record").assertIsDisplayed()
    }

    @Test
    fun tappingAMissedPillOnARowOpensASheetWithAllItsActions() {
        rule.setContent { DenzTheme { HomeRoute() } }

        rule.onNodeWithContentDescription("Missed, sample row 3").performClick()

        rule.onNodeWithText("This sample session was missed").assertIsDisplayed()
        listOf("Reschedule", "Skip", "Swap day").forEach { rule.onNodeWithText(it).assertIsDisplayed() }
    }

    @Test
    fun thePinnedPrimaryActionStaysVisibleAtTheEndOfTheRowsAndRestoresRemovedRows() {
        rule.setContent { DenzTheme { HomeRoute() } }
        rule.onNodeWithContentDescription("Remove sample row 3").performClick()
        rule.onNode(hasScrollAction()).performScrollToIndex(HomeUiState().rows.size - 1)

        rule.onNodeWithText("Restore sample rows").assertIsDisplayed().performClick()

        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Sample row 3"))
        rule.onNodeWithText("Sample row 3").assertIsDisplayed()
        rule.onNodeWithText("Removed sample row 3").assertDoesNotExist()
    }

    @Test
    fun theTopBarShowsSearchAndSortAndTheOverflowMenuRemovesTheFirstSampleRowWithUndo() {
        rule.setContent { DenzTheme { HomeRoute() } }
        rule.onNodeWithContentDescription("Search").assertIsDisplayed()
        rule.onNodeWithContentDescription("Sort").assertIsDisplayed()

        rule.onNodeWithContentDescription("More options").performClick()
        rule.onNodeWithText("Remove first sample row").performClick()

        rule.onNodeWithText("Sample row 1").assertDoesNotExist()
        rule.onNodeWithText("Removed sample row 1").assertIsDisplayed()
    }
}
