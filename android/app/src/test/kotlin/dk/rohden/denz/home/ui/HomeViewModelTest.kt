package dk.rohden.denz.home.ui

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.workout.PendingReview
import dk.rohden.denz.domain.timer.RestTimer
import dk.rohden.denz.testing.FakeHomeSchedule
import dk.rohden.denz.testing.FakeHomeStores
import dk.rohden.denz.testing.FakeHomeWorkouts
import dk.rohden.denz.testing.GatedDispatcher
import dk.rohden.denz.testing.homeExercise
import dk.rohden.denz.testing.homeSchedule
import dk.rohden.denz.testing.liveWorkout
import dk.rohden.denz.testing.loaded
import dk.rohden.denz.testing.newHomeViewModel
import dk.rohden.denz.testing.newTestScope
import dk.rohden.denz.testing.projectedSession
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import java.time.Instant

class HomeViewModelTest {
    private val scope = newTestScope()

    @After
    fun cancelScope() {
        scope.cancel()
    }

    @Test
    fun theCardsAreMappedOnlyWhereTheComputationRuns() {
        val computation = GatedDispatcher()
        val workouts = FakeHomeWorkouts(live = true)
        val schedule = FakeHomeSchedule(homeSchedule(projectedSession("Pull")))
        val viewModel =
            newHomeViewModel(scope = scope, workouts = workouts, schedule = schedule, computation = computation)
        // Every input has its value, and the screen's thread has done none of the mapping.
        assertThat(viewModel.uiState.value.current).isEqualTo(CurrentState.NotLoaded)

        computation.runAll()

        val loaded = viewModel.uiState.value.current as CurrentState.Loaded
        assertThat(loaded.activeWorkout?.name).isEqualTo("Push")
        assertThat(loaded.todayCards.map { it.sessionName }).containsExactly("Pull")

        schedule.snapshot.value = homeSchedule(projectedSession("Legs"))

        assertThat(viewModel.uiState.value.current).isEqualTo(loaded)
        computation.runAll()
        val next = viewModel.uiState.value.current as CurrentState.Loaded
        assertThat(next.todayCards.map { it.sessionName }).containsExactly("Legs")
        computation.open()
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
                assertThat(expectMostRecentItem().workoutLive).isEqualTo(true)

                workouts.live.value = false
                assertThat(expectMostRecentItem().workoutLive).isEqualTo(false)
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
        assertThat(viewModel.uiState.value.loaded.otherCards).containsExactly(OtherCard.Welcome)

        viewModel.markWelcomeHandled()

        assertThat(viewModel.uiState.value.loaded.otherCards).isEmpty()
    }

    @Test
    fun theActiveWorkoutIsPublishedWithItsExerciseNameAndGoesWhenItIsFinished() =
        runTest {
            val workouts = FakeHomeWorkouts(live = true)
            workouts.snapshot.value = liveWorkout()
            workouts.exercises.value = listOf(homeExercise("row", "Cable Row"))
            val viewModel = newHomeViewModel(scope = scope, workouts = workouts)

            viewModel.uiState.test {
                val card = checkNotNull(awaitItem().loaded.activeWorkout)
                assertThat(card.exercise).isEqualTo(ActiveExercise("Cable Row", setNumber = 2, workingSets = 3))

                workouts.snapshot.value = liveWorkout(currentSetId = "row-2")
                assertThat(
                    awaitItem()
                        .loaded.activeWorkout
                        ?.exercise
                        ?.setNumber,
                ).isEqualTo(3)

                workouts.live.value = false
                assertThat(expectMostRecentItem().loaded.activeWorkout).isNull()
            }
        }

    @Test
    fun theRestOfTheLiveWorkoutIsOnItsCardUntilItEnds() {
        val workouts = FakeHomeWorkouts(live = true)
        workouts.snapshot.value = liveWorkout()
        val viewModel = newHomeViewModel(scope = scope, workouts = workouts)
        val rest = RestTimer("rest", "live", "row-0", Instant.EPOCH, Instant.EPOCH.plusSeconds(90), 90)

        workouts.rest.value = rest
        assertThat(
            viewModel.uiState.value.loaded.activeWorkout
                ?.rest,
        ).isEqualTo(rest)

        workouts.rest.value = null
        assertThat(
            viewModel.uiState.value.loaded.activeWorkout
                ?.rest,
        ).isNull()

        workouts.rest.value = rest.copy(workoutId = "another")
        assertThat(
            viewModel.uiState.value.loaded.activeWorkout
                ?.rest,
        ).isNull()
    }

    @Test
    fun theElapsedTimeAndTheRestLeftAreReadFromTheWorkoutsClock() {
        val workouts = FakeHomeWorkouts()
        val viewModel = newHomeViewModel(scope = scope, workouts = workouts)
        workouts.now = Instant.EPOCH.plusSeconds(30)
        val rest = RestTimer("rest", "live", "row-0", Instant.EPOCH, Instant.EPOCH.plusSeconds(90), 90)

        assertThat(viewModel.elapsedMillis(Instant.EPOCH)).isEqualTo(30_000L)
        assertThat(viewModel.restMillisLeft(rest)).isEqualTo(60_000L)
    }

    @Test
    fun reviewNotesKeepTheirOrderAndAReviewedOneIsHiddenBeforeItIsStored() {
        val workouts = FakeHomeWorkouts(reviews = listOf(newer, older))
        val viewModel = newHomeViewModel(scope = scope, workouts = workouts)
        assertThat(viewModel.uiState.value.loaded.reviewNotes).containsExactly(newer, older)

        viewModel.reviews.markReviewed(newer.workoutId)

        assertThat(workouts.reviewed).containsExactly(newer.workoutId)
        assertThat(viewModel.uiState.value.loaded.reviewNotes).containsExactly(older)
        workouts.reviewWrite.complete(true)
        assertThat(viewModel.uiState.value.loaded.reviewNotes).containsExactly(older)
        assertThat(viewModel.uiState.value.writeFailed).isFalse()
    }

    @Test
    fun aReviewThatCannotBeStoredBringsTheNoteBackWithAMessage() {
        val workouts = FakeHomeWorkouts(reviews = listOf(newer))
        val viewModel = newHomeViewModel(scope = scope, workouts = workouts)
        viewModel.reviews.markReviewed(newer.workoutId)

        workouts.reviewWrite.complete(false)

        assertThat(viewModel.uiState.value.loaded.reviewNotes).containsExactly(newer)
        assertThat(viewModel.uiState.value.writeFailed).isTrue()
        viewModel.reviews.writeFailureShown()
        assertThat(viewModel.uiState.value.writeFailed).isFalse()
    }

    private val newer = PendingReview("newer", "Pull", 2)
    private val older = PendingReview("older", "Push", 1)
}
