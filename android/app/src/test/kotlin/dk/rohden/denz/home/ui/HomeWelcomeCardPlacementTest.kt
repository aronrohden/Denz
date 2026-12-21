package dk.rohden.denz.home.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.testing.NoWelcomeActions
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class HomeWelcomeCardPlacementTest {
    @get:Rule
    val rule = createComposeRule()

    private var uiState by mutableStateOf(HomeUiState())

    @Test
    fun aCardThatArrivesAfterTheFirstFrameAppearsAtTheTopAboveThePlaceholder() {
        showHome()

        uiState = uiState.copy(welcome = WelcomeUiState(cardVisible = true))
        rule.waitForIdle()

        rule.onNodeWithText("Set your name and units").assertIsDisplayed()
        val cardTop =
            rule
                .onNodeWithText("Set your name and units")
                .fetchSemanticsNode()
                .boundsInRoot.top
        val placeholderTop =
            rule
                .onNodeWithText(PLACEHOLDER)
                .fetchSemanticsNode()
                .boundsInRoot.top
        assertThat(cardTop).isLessThan(placeholderTop)
    }

    @Test
    fun aCardThatArrivesWhileTheUserHasScrolledDownDoesNotPullTheListBackToTheTop() {
        showHome()
        rule.onNode(hasScrollAction()).performScrollToIndex(SCROLLED_ROW)
        val scrolledTop =
            rule
                .onNodeWithText("Sample row $SCROLLED_ROW")
                .fetchSemanticsNode()
                .boundsInRoot.top

        uiState = uiState.copy(welcome = WelcomeUiState(cardVisible = true))
        rule.waitForIdle()

        val afterTop =
            rule
                .onNodeWithText("Sample row $SCROLLED_ROW")
                .fetchSemanticsNode()
                .boundsInRoot.top
        assertThat(afterTop).isEqualTo(scrolledTop)
    }

    private fun showHome() {
        rule.setContent {
            DenzTheme {
                HomeScreen(
                    uiState = uiState,
                    onRemoveRow = {},
                    onRestoreRows = {},
                    onUndo = {},
                    onUndoPromptDismiss = {},
                    welcomeActions = NoWelcomeActions,
                )
            }
        }
    }

    private companion object {
        const val PLACEHOLDER = "Placeholder: Home arrives with the home-current change"
        const val SCROLLED_ROW = 10
    }
}
