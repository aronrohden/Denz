package dk.rohden.denz.home.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThanOrEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.data.workout.PendingReview
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.testing.FakeHomeStores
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

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class HomeOtherCardsTest {
    private val scope = newTestScope()

    @get:Rule
    val rule = createComposeRule()

    @After
    fun cancelScope() {
        scope.cancel()
    }

    @Test
    fun theWelcomeCardWithSetAndLaterIsBelowTheWorkoutContent() {
        showHome(FakeHomeStores())

        val workoutBottom = bounds(WORKOUT).bottom
        assertThat(bounds(string(R.string.home_welcome_title)).top).isGreaterThanOrEqualTo(workoutBottom)
        rule.onNodeWithText(string(R.string.home_welcome_set)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.home_welcome_later)).assertIsDisplayed()
    }

    @Test
    fun laterRemovesTheCardAndTheRestOfTheViewStaysAsItWas() {
        showHome(FakeHomeStores())
        val workout = bounds(WORKOUT)

        rule.onNodeWithText(string(R.string.home_welcome_later)).performClick()

        rule.onNodeWithText(string(R.string.home_welcome_title)).assertDoesNotExist()
        assertThat(bounds(WORKOUT)).isEqualTo(workout)
        rule.onNodeWithText(string(R.string.workout_start_empty)).assertIsDisplayed()
    }

    @Test
    fun nothingIsShownBelowTheWorkoutContentWhenNoCardApplies() {
        showHome(FakeHomeStores(welcomeHandled = true))

        rule.onNodeWithText(WORKOUT).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.home_welcome_title)).assertDoesNotExist()
    }

    private fun bounds(text: String) = rule.onNodeWithText(text).fetchSemanticsNode().boundsInRoot

    private fun showHome(stores: FakeHomeStores) {
        val workouts = FakeHomeWorkouts(reviews = listOf(PendingReview("review", WORKOUT, 1)))
        val viewModel = newHomeViewModel(stores, scope, workouts)
        rule.setContent { DenzTheme { TestHomeRoute(viewModel) } }
    }

    private companion object {
        const val WORKOUT = "Workout content"
    }
}
