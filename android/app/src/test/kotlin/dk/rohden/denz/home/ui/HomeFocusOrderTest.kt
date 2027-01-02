package dk.rohden.denz.home.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import assertk.assertThat
import assertk.assertions.isEmpty
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.testing.FakeHomeStores
import dk.rohden.denz.testing.FontScaleCase
import dk.rohden.denz.testing.TestHomeRoute
import dk.rohden.denz.testing.inReadingOrder
import dk.rohden.denz.testing.isControlOrHeading
import dk.rohden.denz.testing.newHomeViewModel
import dk.rohden.denz.testing.newTestScope
import dk.rohden.denz.testing.string
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

@RunWith(ParameterizedRobolectricTestRunner::class)
class HomeFocusOrderTest(
    private val case: FontScaleCase,
) {
    private val scope = newTestScope()
    private val viewModel = newHomeViewModel(FakeHomeStores(), scope)

    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @After
    fun cancelScope() {
        scope.cancel()
    }

    @Test
    fun controlsOnTheSameLineReceiveFocusFromLeftToRight() {
        rule.setContent { DenzTheme { TestHomeRoute(viewModel) } }

        val controls =
            rule
                .onRoot()
                .fetchSemanticsNode()
                .inReadingOrder()
                .filter { SemanticsActions.OnClick in it.config && it.layoutInfo.isPlaced }
                .map { it.boundsInRoot }
        // Content scrolls on behind the pinned action, which is not on a line with it.
        val pinned = rule.onNode(hasText(string(R.string.workout_start_empty)) and hasClickAction())
        val pinnedBounds = pinned.fetchSemanticsNode().boundsInRoot
        val outOfOrder =
            controls.zipWithNext().filter { (previous, next) ->
                val sameLine = next.top < previous.bottom && next.bottom > previous.top
                sameLine && next != pinnedBounds && next.left < previous.left
            }

        assertThat(outOfOrder).isEmpty()
    }

    @Test
    fun theWholeScreenIsReadFromTheTopThroughTheCardsToThePinnedAction() {
        rule.setContent { DenzTheme { TestHomeRoute(viewModel) } }

        val stops =
            rule
                .onRoot()
                .fetchSemanticsNode()
                .inReadingOrder()
                .filter { it.isControlOrHeading() && it.layoutInfo.isPlaced && !it.boundsInRoot.isEmpty }
        val pinnedIndex =
            stops.indexOfFirst {
                it.config.getOrNull(SemanticsProperties.Text)?.any { text ->
                    text.text ==
                        string(R.string.workout_start_empty)
                } ==
                    true
            }
        val pinnedTop = stops[pinnedIndex].boundsInRoot.top
        val readableBeforePinned = stops.take(pinnedIndex).map { it.boundsInRoot }.filter { it.bottom <= pinnedTop }

        val outOfOrder =
            readableBeforePinned.zipWithNext().filterNot { (previous, next) ->
                val sameLine = next.top < previous.bottom && next.bottom > previous.top
                if (sameLine) next.center.x >= previous.center.x else next.center.y > previous.center.y
            }
        assertThat(outOfOrder).isEmpty()
        assertThat(stops.drop(pinnedIndex + 1).map { it.boundsInRoot }.filter { it.bottom <= pinnedTop }).isEmpty()
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<FontScaleCase> = FontScaleCase.all
    }
}
