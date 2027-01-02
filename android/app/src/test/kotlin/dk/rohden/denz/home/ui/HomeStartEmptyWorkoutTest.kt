package dk.rohden.denz.home.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.testing.FakeHomeSchedule
import dk.rohden.denz.testing.FakeHomeStores
import dk.rohden.denz.testing.TestHomeRoute
import dk.rohden.denz.testing.screenTitle
import dk.rohden.denz.testing.string
import dk.rohden.denz.workout.ui.WorkoutFlowBase
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

internal class HomeStartEmptyWorkoutTest : WorkoutFlowBase() {
    @Test
    fun startEmptyWorkoutOpensTheWorkoutScreenWithAnEmptyQuickWorkout() {
        showPlan()
        rule.navigationItem(R.string.home_title).performClick()
        awaitText(string(R.string.workout_start_empty))

        rule.onNodeWithText(string(R.string.workout_start_empty)).performClick()

        awaitWorkoutScreen()
        awaitText(string(R.string.workout_no_exercises))
        val workout = checkNotNull(workouts.store.workout.value)
        assertThat(workout.name).isEqualTo(string(R.string.workout_quick_name))
        assertThat(workout.exercises).isEmpty()
    }

    @Test
    fun aColdStartDuringALiveWorkoutNeverOffersToStartAnEmptyOne() {
        data.seed()
        // Not workouts.await: the start answers on the main thread, which it would block.
        val start = data.scope.async { workouts.starter.startQuick() }
        awaitStored { start.isCompleted }
        workouts.endProcess()
        val viewModel =
            HomeViewModel(
                FakeHomeStores(welcomeHandled = true),
                data.scope,
                homeWorkouts(),
                FakeHomeSchedule(),
                SavedStateHandle(),
                observationScope = data.scope,
            )
        val seen = CopyOnWriteArrayList<Boolean?>()
        data.scope.launch { viewModel.uiState.collect { seen += it.workoutLive } }

        rule.setContent {
            DenzTheme {
                TestHomeRoute(viewModel)
            }
        }
        awaitStored { viewModel.uiState.value.workoutLive == true }

        assertThat(seen.distinct()).containsExactly(null, true)
        rule.onNodeWithText(string(R.string.workout_start_empty)).assertDoesNotExist()
        rule.screenTitle(R.string.home_title).assertIsDisplayed()
    }
}
