package dk.rohden.denz.home.ui

import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.PerformedState
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.domain.schedule.StartAheadChoice
import dk.rohden.denz.recovery.ui.RecoveryPillModel
import dk.rohden.denz.schedule.ui.StartActionResult
import dk.rohden.denz.schedule.ui.StartAheadSheetModel
import dk.rohden.denz.testing.FakeHomeSchedule
import dk.rohden.denz.testing.FakeHomeStores
import dk.rohden.denz.testing.FakeHomeWorkouts
import dk.rohden.denz.testing.HOME_TODAY
import dk.rohden.denz.testing.STARTED_WORKOUT_ID
import dk.rohden.denz.testing.homeSchedule
import dk.rohden.denz.testing.loaded
import dk.rohden.denz.testing.muscle
import dk.rohden.denz.testing.newHomeViewModel
import dk.rohden.denz.testing.newTestScope
import dk.rohden.denz.testing.performedWorkout
import dk.rohden.denz.testing.plannedPlan
import dk.rohden.denz.testing.projectedSession
import dk.rohden.denz.testing.taggedBlock
import dk.rohden.denz.testing.taggedExercise
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test

class HomeCardsViewModelTest {
    private val scope = newTestScope()
    private val pull = projectedSession("Pull")
    private val legs = projectedSession("Legs", HOME_TODAY.plusDays(1))
    private val schedule = FakeHomeSchedule(homeSchedule(pull, legs))
    private val workouts = FakeHomeWorkouts()
    private val chest = RecoveryPillModel("Chest", 24, 48, 0, emptyList())

    @After
    fun cancelScope() {
        scope.cancel()
    }

    @Test
    fun nothingIsShownUntilTheLiveWorkoutTheScheduleTheReviewsAndTheWelcomeInputsAreRead() =
        runTest {
            val stores = FakeHomeStores(welcomeHandled = true, emitInitially = false)
            val schedule = FakeHomeSchedule(snapshot = null)
            val workouts = FakeHomeWorkouts(live = null)
            val viewModel = viewModel(schedule, workouts, stores)

            viewModel.uiState.test {
                assertThat(awaitItem().current).isEqualTo(CurrentState.NotLoaded)

                // The welcome inputs change nothing that is shown by themselves.
                stores.emitAll()
                expectNoEvents()

                schedule.snapshot.value = homeSchedule(pull)
                expectNoEvents()

                workouts.live.value = false
                val loaded = expectMostRecentItem().loaded
                assertThat(loaded.todayCards.map { it.sessionName }).containsExactly("Pull")
                assertThat(loaded.noActiveProgram).isFalse()
            }
        }

    @Test
    fun aCardIsShownAtOnceAndItsSessionJoinsLaterAndFollowsPlanEdits() {
        val viewModel = viewModel()
        val before =
            viewModel.uiState.value.loaded.todayCards
                .single()
        assertThat(before.sessionName).isEqualTo("Pull")
        assertThat(before.length).isEqualTo(CardLength.Unknown)

        schedule.sessions.value = mapOf("Pull" to plannedPlan("Pull", 45))
        assertThat(todayCard(viewModel).length).isEqualTo(CardLength.Minutes(45))

        schedule.sessions.value = mapOf("Pull" to plannedPlan("Pull", 52))
        assertThat(todayCard(viewModel).length).isEqualTo(CardLength.Minutes(52))
    }

    @Test
    fun theMusclesJoinWithTheSessionAndFollowTagAndPlanChanges() {
        val viewModel = viewModel()
        assertThat(todayCard(viewModel).targets).isNull()

        workouts.exercises.value = listOf(taggedExercise("press", muscle("chest", "Chest")))
        schedule.sessions.value = mapOf("Pull" to plannedPlan("Pull", 45))
        assertThat(targetNames(viewModel)).containsExactly("Chest")

        // The exercise is tagged anew.
        workouts.exercises.value =
            listOf(
                taggedExercise("press", muscle("lats", "Lats"), muscle("biceps", "Biceps")),
                taggedExercise("curl", muscle("forearms", "Forearms")),
            )
        assertThat(targetNames(viewModel)).containsExactly("Lats", "Biceps")

        // An exercise is added to the plan.
        val plan = plannedPlan("Pull", 45)
        schedule.sessions.value = mapOf("Pull" to plan.copy(blocks = plan.blocks + taggedBlock("curl")))
        assertThat(targetNames(viewModel)).containsExactly("Lats", "Forearms", "Biceps")
    }

    @Test
    fun aScheduleChangeFromSyncOrAPushMovesTheNextUpCard() {
        val viewModel = viewModel()
        assertThat(
            viewModel.uiState.value.loaded.nextUp
                ?.sessionName,
        ).isEqualTo("Legs")

        val pushed = projectedSession("Legs", HOME_TODAY.plusDays(2))
        val run = projectedSession("Run", HOME_TODAY.plusDays(1), program = "Endurance")
        schedule.snapshot.value = homeSchedule(pull, pushed, run)

        assertThat(
            viewModel.uiState.value.loaded.nextUp
                ?.sessionName,
        ).isEqualTo("Run")
    }

    @Test
    fun atMidnightTheCardsOfTheNewDayAreShownWithTheViewKept() {
        val viewModel = viewModel()
        viewModel.selectView(HomeView.PROGRESS)

        schedule.snapshot.value =
            homeSchedule(
                projectedSession("Pull", status = SessionStatus.MISSED),
                projectedSession("Legs", HOME_TODAY.plusDays(1), status = SessionStatus.TODAY),
                today = HOME_TODAY.plusDays(1),
            )

        val loaded = viewModel.uiState.value.loaded
        assertThat(loaded.todayCards.map { it.sessionName }).containsExactly("Legs")
        assertThat(loaded.nextUp).isNull()
        assertThat(viewModel.uiState.value.selectedView).isEqualTo(HomeView.PROGRESS)
    }

    @Test
    fun aWorkoutStartingElsewhereOnThisScreenTurnsTheCardInProgress() {
        val viewModel = viewModel()

        schedule.snapshot.value = homeSchedule(pull.copy(status = SessionStatus.DONE))
        schedule.performed.value = listOf(performedWorkout(pull, PerformedState.STARTED))

        assertThat(todayCard(viewModel).status).isEqualTo(CardStatus.IN_PROGRESS)
        assertThat(viewModel.logDestination("log-Pull")).isEqualTo("log-Pull")
    }

    @Test
    fun startAsksSchedulingAndOpensTheWorkoutOnce() {
        val viewModel = viewModel()

        viewModel.starts.start(pull.occurrence)
        viewModel.starts.start(pull.occurrence)

        assertThat(schedule.starts).containsExactly(pull.occurrence to null)
        assertThat(viewModel.uiState.value.startedWorkoutId).isEqualTo(STARTED_WORKOUT_ID)
        assertThat(viewModel.uiState.value.starting).isTrue()
        workouts.live.value = true
        assertThat(viewModel.uiState.value.starting).isFalse()
        assertThat(
            viewModel.uiState.value.loaded.nextUp
                ?.action,
        ).isNull()
    }

    @Test
    fun aStartThatNeedsAChoiceAsksForItAndStartsWithIt() {
        val sheet = StartAheadSheetModel("Legs", emptyList())
        schedule.startResult = { choice ->
            if (choice == null) StartActionResult.NeedsChoice(sheet) else StartActionResult.Started("early")
        }
        val viewModel = viewModel()

        viewModel.starts.start(legs.occurrence)
        assertThat(viewModel.uiState.value.startAheadSheet).isEqualTo(sheet)
        assertThat(viewModel.uiState.value.startedWorkoutId).isNull()
        viewModel.starts.confirm(StartAheadChoice.SKIP_SKIPPED_OVER)

        assertThat(schedule.starts)
            .containsExactly(legs.occurrence to null, legs.occurrence to StartAheadChoice.SKIP_SKIPPED_OVER)
        assertThat(viewModel.uiState.value.startAheadSheet).isNull()
        assertThat(viewModel.uiState.value.startedWorkoutId).isEqualTo("early")
    }

    @Test
    fun aDismissedChoiceStartsNothingAndARefusedStartLeavesStartFree() {
        schedule.startResult = { StartActionResult.NeedsChoice(StartAheadSheetModel("Legs", emptyList())) }
        val viewModel = viewModel()
        viewModel.starts.start(legs.occurrence)

        viewModel.starts.dismiss()
        viewModel.starts.confirm(StartAheadChoice.MOVE_SKIPPED_OVER)
        assertThat(schedule.starts).containsExactly(legs.occurrence to null)

        schedule.startResult = { StartActionResult.Unavailable }
        viewModel.starts.start(pull.occurrence)
        assertThat(viewModel.uiState.value.starting).isFalse()
        assertThat(viewModel.uiState.value.startedWorkoutId).isNull()
    }

    @Test
    fun cardsThatOfferAStartShowTheirRecoveryWarningAndStartIsNotGatedByIt() {
        schedule.warning = { chest }
        val viewModel = viewModel()

        assertThat(todayCard(viewModel).recoveryWarning).isEqualTo(chest)
        assertThat(
            viewModel.uiState.value.loaded.nextUp
                ?.recoveryWarning,
        ).isEqualTo(chest)
        viewModel.starts.start(pull.occurrence)

        assertThat(schedule.starts).containsExactly(pull.occurrence to null)
    }

    @Test
    fun withoutAWarningSuchAsWithRecoveryOffNoneIsShown() {
        val viewModel = viewModel()

        assertThat(todayCard(viewModel).recoveryWarning).isNull()
        assertThat(
            viewModel.uiState.value.loaded.nextUp
                ?.recoveryWarning,
        ).isNull()
    }

    @Test
    fun aDoneSessionIsNotCheckedAndHasNoWarning() {
        val checked = mutableListOf<OccurrenceKey>()
        schedule.warning = {
            checked += it.occurrence
            chest
        }
        schedule.snapshot.value = homeSchedule(pull.copy(status = SessionStatus.DONE), legs)
        schedule.performed.value = listOf(performedWorkout(pull, PerformedState.COMPLETED))

        val viewModel = viewModel()

        assertThat(todayCard(viewModel).recoveryWarning).isNull()
        assertThat(checked.distinct()).containsExactly(legs.occurrence)
    }

    @Test
    fun theCardIsShownWhileItsCheckRunsAndStartWorksMeanwhile() {
        val result = CompletableDeferred<RecoveryPillModel?>()
        schedule.warning = { result.await() }
        val viewModel = viewModel()

        assertThat(todayCard(viewModel).action).isEqualTo(CardAction.START)
        assertThat(todayCard(viewModel).recoveryWarning).isNull()
        viewModel.starts.start(pull.occurrence)
        assertThat(schedule.starts).containsExactly(pull.occurrence to null)

        result.complete(chest)
        assertThat(todayCard(viewModel).recoveryWarning).isEqualTo(chest)
    }

    @Test
    fun aFailedCheckLeavesTheCardWithoutAWarningAndTheCheckRunsAgainAtTheNextMinute() {
        var fail = true
        schedule.warning = { if (fail) error("unreadable") else chest }
        val viewModel = viewModel()
        assertThat(todayCard(viewModel).recoveryWarning).isNull()

        fail = false
        schedule.minutes.value = 1

        assertThat(todayCard(viewModel).recoveryWarning).isEqualTo(chest)
    }

    @Test
    fun withoutAnActiveProgramThereIsAnEmptyStateAndNoCard() {
        val viewModel = viewModel(FakeHomeSchedule(homeSchedule()))

        val loaded = viewModel.uiState.value.loaded

        assertThat(loaded.noActiveProgram).isTrue()
        assertThat(loaded.todayCards).isEmpty()
        assertThat(loaded.nextUp).isNull()
        assertThat(viewModel.uiState.value.workoutLive).isEqualTo(false)
    }

    private fun targetNames(viewModel: HomeViewModel) =
        checkNotNull(todayCard(viewModel).targets).muscles.map { it.name }

    private fun todayCard(viewModel: HomeViewModel) =
        viewModel.uiState.value.loaded.todayCards
            .single()

    private fun viewModel(
        schedule: FakeHomeSchedule = this.schedule,
        workouts: FakeHomeWorkouts = this.workouts,
        stores: FakeHomeStores = FakeHomeStores(welcomeHandled = true),
    ) = newHomeViewModel(stores, scope, workouts, schedule = schedule)
}
