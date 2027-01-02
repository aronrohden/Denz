package dk.rohden.denz.home.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.data.workout.PendingReview
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.navigation.WithWindowSize
import dk.rohden.denz.testing.FakeHomeWorkouts
import dk.rohden.denz.testing.TestHomeRoute
import dk.rohden.denz.testing.newHomeViewModel
import dk.rohden.denz.testing.newTestScope
import dk.rohden.denz.testing.string
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val WORKOUT = "Workout content"
private val PHONE = DpSize(411.dp, 891.dp)
private val PHONE_LANDSCAPE = DpSize(891.dp, 411.dp)
private val TABLET = DpSize(1280.dp, 800.dp)

/** One view at a time, with the toggle and swipe, whatever the window's width. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w1280dp-h891dp")
class HomeWindowWidthTest {
    private val scope = newTestScope()
    private val viewModel =
        newHomeViewModel(
            scope = scope,
            workouts = FakeHomeWorkouts(reviews = listOf(PendingReview("review", WORKOUT, 1))),
        )
    private var window by mutableStateOf(TABLET)

    @get:Rule
    val rule = createComposeRule()

    @After
    fun cancelScope() {
        scope.cancel()
    }

    @Test
    fun aTabletInLandscapeOpensOnCurrentWithTheToggleAndOnlyTheCurrentView() {
        showHome()

        toggle(R.string.home_view_current).assertIsSelected()
        toggle(R.string.home_view_progress).assertIsDisplayed()
        rule.onNodeWithText(WORKOUT).assertIsDisplayed()
        rule.onNodeWithText(placeholder()).assertDoesNotExist()
    }

    @Test
    fun aSwipeOnATabletShowsProgress() {
        showHome()

        rule.onRoot().performTouchInput { swipeLeft() }

        rule.onNodeWithText(placeholder()).assertIsDisplayed()
        rule.onNodeWithText(WORKOUT).assertDoesNotExist()
        toggle(R.string.home_view_progress).assertIsSelected()
    }

    @Test
    fun aPhoneTurnedToLandscapeKeepsProgress() {
        window = PHONE
        val restoration = StateRestorationTester(rule)
        restoration.setContent { Home() }
        toggle(R.string.home_view_progress).performClick()
        rule.waitForIdle()

        rule.runOnIdle { window = PHONE_LANDSCAPE }
        restoration.emulateSavedInstanceStateRestore()

        assertOnlyProgressIsShown()
    }

    @Test
    fun aWindowMadeAsNarrowAsAPhoneAndWideAgainKeepsProgress() {
        showHome()
        toggle(R.string.home_view_progress).performClick()

        listOf(PHONE, TABLET).forEach { size ->
            rule.runOnIdle { window = size }

            assertOnlyProgressIsShown()
        }
    }

    private fun assertOnlyProgressIsShown() {
        toggle(R.string.home_view_progress).assertIsSelected()
        rule.onNodeWithText(placeholder()).assertIsDisplayed()
        rule.onNodeWithText(WORKOUT).assertDoesNotExist()
        assertThat(viewModel.uiState.value.selectedView).isEqualTo(HomeView.PROGRESS)
    }

    private fun showHome() = rule.setContent { Home() }

    @Composable
    private fun Home() {
        DenzTheme {
            WithWindowSize(window.width.value.toInt(), window.height.value.toInt()) { TestHomeRoute(viewModel) }
        }
    }

    private fun toggle(label: Int) = rule.onNode(isSelectable() and hasText(string(label)))

    private fun placeholder() = string(R.string.home_progress_placeholder)
}
