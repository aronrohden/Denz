package dk.rohden.denz.home.ui

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.testing.FakeHomeStores
import dk.rohden.denz.testing.FakeHomeWorkouts
import dk.rohden.denz.testing.newHomeViewModel
import dk.rohden.denz.testing.newTestScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test

class HomeViewModelTest {
    private val scope = newTestScope()

    @After
    fun cancelScope() {
        scope.cancel()
    }

    @Test
    fun aFreshLaunchOpensCurrentAlsoAfterProgressWasChosenBefore() {
        newHomeViewModel(scope = scope).selectView(HomeView.PROGRESS)

        val relaunched = newHomeViewModel(scope = scope)

        assertThat(relaunched.uiState.value.selectedView).isEqualTo(HomeView.CURRENT)
    }

    @Test
    fun theChosenViewIsPublishedAndRestoredFromTheSavedState() =
        runTest {
            val savedState = SavedStateHandle()
            val viewModel = newHomeViewModel(scope = scope, savedState = savedState)

            viewModel.uiState.test {
                assertThat(awaitItem().selectedView).isEqualTo(HomeView.CURRENT)

                viewModel.selectView(HomeView.PROGRESS)

                assertThat(awaitItem().selectedView).isEqualTo(HomeView.PROGRESS)
            }
            val recreated = newHomeViewModel(scope = scope, savedState = savedState)
            assertThat(recreated.uiState.value.selectedView).isEqualTo(HomeView.PROGRESS)
        }

    @Test
    fun choosingAViewStoresNothingOnTheDeviceOrInTheUsersData() {
        val stores = FakeHomeStores()
        val viewModel = newHomeViewModel(stores, scope)

        viewModel.selectView(HomeView.PROGRESS)

        assertThat(stores.nameWrites).isEmpty()
        assertThat(stores.weightWrites).isEmpty()
        assertThat(stores.distanceWrites).isEmpty()
        assertThat(stores.handledWrites).isEmpty()
    }

    @Test
    fun whetherAWorkoutIsLiveIsUnknownUntilItIsToldAndThenFollowed() =
        runTest {
            val workouts = FakeHomeWorkouts(live = null)
            val viewModel = newHomeViewModel(scope = scope, workouts = workouts)

            viewModel.uiState.test {
                assertThat(awaitItem().workoutLive).isNull()

                workouts.live.value = true
                assertThat(awaitItem().workoutLive).isEqualTo(true)

                workouts.live.value = false
                assertThat(awaitItem().workoutLive).isEqualTo(false)
            }
        }

    @Test
    fun aQuickStartIsPublishedUntilItsWorkoutIsOpened() {
        val viewModel = newHomeViewModel(scope = scope)

        viewModel.startEmpty()
        assertThat(viewModel.uiState.value.startedWorkoutId).isEqualTo("quick-1")

        viewModel.startedWorkoutOpened()
        assertThat(viewModel.uiState.value.startedWorkoutId).isNull()
    }

    @Test
    fun aRefusedSecondTapKeepsTheWorkoutOfTheFirst() {
        val workouts = FakeHomeWorkouts()
        val viewModel = newHomeViewModel(scope = scope, workouts = workouts)

        viewModel.startEmpty()
        viewModel.startEmpty()

        assertThat(workouts.quickStarts).isEqualTo(1)
        assertThat(viewModel.uiState.value.startedWorkoutId).isEqualTo("quick-1")
    }

    @Test
    fun theWelcomeCardIsTheOnlyOtherCardAndGoesOnceHandled() {
        val viewModel = newHomeViewModel(FakeHomeStores(), scope)
        assertThat(viewModel.uiState.value.otherCards).containsExactly(OtherCard.Welcome)

        viewModel.markWelcomeHandled()

        assertThat(viewModel.uiState.value.otherCards).isEmpty()
    }
}
