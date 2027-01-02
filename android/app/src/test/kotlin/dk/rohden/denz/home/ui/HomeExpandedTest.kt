package dk.rohden.denz.home.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThanOrEqualTo
import assertk.assertions.isLessThanOrEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.navigation.WithWindowWidth
import dk.rohden.denz.testing.FakeHomeWorkouts
import dk.rohden.denz.testing.NoWelcomeActions
import dk.rohden.denz.testing.NoWorkoutActions
import dk.rohden.denz.testing.TALL_CONTENT_ROWS
import dk.rohden.denz.testing.TestHomeRoute
import dk.rohden.denz.testing.newHomeViewModel
import dk.rohden.denz.testing.newTestScope
import dk.rohden.denz.testing.scrollCurrentViewToEnd
import dk.rohden.denz.testing.string
import dk.rohden.denz.testing.tallWorkoutContent
import dk.rohden.denz.testing.workoutRow
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w840dp-h800dp")
class HomeExpandedTest {
    private val scope = newTestScope()
    private val viewModel =
        newHomeViewModel(scope = scope, workouts = FakeHomeWorkouts(reviews = tallWorkoutContent()))
    private var widthDp by mutableIntStateOf(EXPANDED)

    @get:Rule
    val rule = createComposeRule()

    @After
    fun cancelScope() {
        scope.cancel()
    }

    @Test
    fun bothViewsAreSideBySideWithCurrentOnTheStartSideAndNoToggle() {
        showHome()

        val current =
            rule
                .onNodeWithText(workoutRow(0))
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot
        val progress =
            rule
                .onNodeWithText(placeholder())
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot
        val middle =
            rule
                .onRoot()
                .fetchSemanticsNode()
                .boundsInRoot.center.x
        assertThat(current.right).isLessThanOrEqualTo(middle)
        assertThat(progress.left).isGreaterThanOrEqualTo(middle)
        rule.onNode(isSelectable() and hasText(string(R.string.home_view_current))).assertDoesNotExist()
        rule.onNode(isSelectable() and hasText(string(R.string.home_view_progress))).assertDoesNotExist()
    }

    @Test
    fun swipingDoesNotSwitchViews() {
        showHome()

        rule.onRoot().performTouchInput { swipeLeft() }
        rule.onRoot().performTouchInput { swipeRight() }

        rule.onNodeWithText(workoutRow(0)).assertIsDisplayed()
        rule.onNodeWithText(placeholder()).assertIsDisplayed()
    }

    @Test
    fun scrollingTheCurrentViewDoesNotScrollTheProgressView() {
        val progressScroll = ScrollState(0)
        rule.setContent {
            DenzTheme {
                HomeScreen(
                    uiState =
                        HomeUiState(
                            workoutLive = false,
                            current = CurrentState.Loaded(reviewNotes = tallWorkoutContent()),
                        ),
                    expanded = true,
                    onSelectView = {},
                    onStartEmpty = {},
                    welcomeActions = NoWelcomeActions,
                    workoutActions = NoWorkoutActions,
                    progressContent = {
                        Column(Modifier.verticalScroll(progressScroll)) {
                            repeat(TALL_CONTENT_ROWS) { Text("Progress row $it") }
                        }
                    },
                )
            }
        }
        rule.scrollCurrentViewToEnd()
        rule.onNodeWithText(workoutRow(TALL_CONTENT_ROWS - 1)).assertIsDisplayed()

        assertThat(progressScroll.value).isEqualTo(0)
    }

    @Test
    fun narrowingTheWindowShowsTheToggleWithCurrentSelected() {
        viewModel.selectView(HomeView.PROGRESS)
        showHome()

        rule.runOnIdle { widthDp = EXPANDED - 1 }

        rule.onNode(isSelectable() and hasText(string(R.string.home_view_current))).assertIsSelected()
        rule.onNodeWithText(workoutRow(0)).assertIsDisplayed()
        rule.onNodeWithText(placeholder()).assertDoesNotExist()
        assertThat(viewModel.uiState.value.selectedView).isEqualTo(HomeView.CURRENT)
    }

    private fun showHome() {
        rule.setContent {
            DenzTheme {
                WithWindowWidth(widthDp) {
                    TestHomeRoute(viewModel)
                }
            }
        }
    }

    private fun placeholder() = string(R.string.home_progress_placeholder)

    private companion object {
        const val EXPANDED = 840
    }
}
