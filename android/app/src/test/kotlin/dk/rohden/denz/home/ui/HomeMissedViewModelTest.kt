package dk.rohden.denz.home.ui

import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.designsystem.UndoPromptSuffix
import dk.rohden.denz.domain.schedule.ProjectionEntry
import dk.rohden.denz.domain.schedule.ScheduleIntent
import dk.rohden.denz.domain.schedule.ScheduleScope
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.schedule.ui.ScheduleActionReceipt
import dk.rohden.denz.testing.FakeHomeSchedule
import dk.rohden.denz.testing.HOME_TODAY
import dk.rohden.denz.testing.homeSchedule
import dk.rohden.denz.testing.newHomeViewModel
import dk.rohden.denz.testing.newTestScope
import dk.rohden.denz.testing.projectedSession
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test

class HomeMissedViewModelTest {
    private val scope = newTestScope()
    private val pull = missed("Pull")
    private val row = missed("Row", planOrder = 1)
    private val legs = projectedSession("Legs", HOME_TODAY.plusDays(1))
    private val schedule = FakeHomeSchedule(homeSchedule(pull, legs))
    private val actions = schedule.actions

    @After
    fun cancelScope() {
        scope.cancel()
    }

    @Test
    fun skipAndPickUpTheSlackApplyTheirIntent() {
        val viewModel = viewModel()

        viewModel.missed.skip("Strength")
        viewModel.missed.pickUpTheSlack("Strength")

        assertThat(actions.intents)
            .containsExactly(ScheduleIntent.SkipPendingMissed, ScheduleIntent.PickUpTheSlack)
    }

    @Test
    fun aDayOfOneSessionIsPushedWithoutAsking() {
        val viewModel = viewModel()

        viewModel.missed.push("Strength", pull.occurrence)

        assertThat(actions.intents).containsExactly(ScheduleIntent.Push(pull.occurrence, ScheduleScope.SESSION))
        assertThat(viewModel.uiState.value.pushScopes).isEmpty()
    }

    @Test
    fun aDayOfTwoSessionsAsksForTheScopeAndADismissedQuestionPushesNothing() {
        schedule.snapshot.value = homeSchedule(pull, row, legs)
        val viewModel = viewModel()

        viewModel.missed.push("Strength", pull.occurrence)
        assertThat(viewModel.uiState.value.pushScopes).containsExactly(ScheduleScope.SESSION, ScheduleScope.DAY)
        viewModel.missed.dismissScopes()
        viewModel.missed.pushWith(ScheduleScope.DAY)
        assertThat(actions.intents).isEmpty()

        viewModel.missed.push("Strength", pull.occurrence)
        viewModel.missed.pushWith(ScheduleScope.DAY)

        assertThat(actions.intents).containsExactly(ScheduleIntent.Push(pull.occurrence, ScheduleScope.DAY))
        assertThat(viewModel.uiState.value.pushScopes).isEmpty()
    }

    @Test
    fun theUndoOfferOfTheScheduleActionsIsShownWithItsWarningAndUndoneOrDismissed() =
        runTest {
            val viewModel = viewModel()
            val warned =
                UndoPrompt(
                    1,
                    R.string.schedule_applied_start_early,
                    "",
                    UndoPromptSuffix(R.string.schedule_undo_recovery_warning, listOf("Chest", 24L, 48L)),
                )

            viewModel.uiState.test {
                assertThat(awaitItem().undoPrompt).isNull()
                actions.undoPrompt.value = warned.copy(suffix = null)
                assertThat(awaitItem().undoPrompt).isEqualTo(warned.copy(suffix = null))
                actions.undoPrompt.value = warned
                assertThat(awaitItem().undoPrompt).isEqualTo(warned)

                viewModel.missed.undo(1)
                viewModel.missed.dismissUndo(1)

                assertThat(awaitItem().undoPrompt).isNull()
            }
            assertThat(actions.undone).containsExactly(1L)
            assertThat(actions.dismissed).containsExactly(1L)
        }

    @Test
    fun aRejectedWriteOrUndoIsToldUntilItsMessageIsGone() {
        val write = CompletableDeferred<Boolean>()
        actions.receipt = ScheduleActionReceipt(UndoPrompt(1, R.string.schedule_applied_skip_missed, ""), write)
        actions.undoWrite = CompletableDeferred(false)
        val viewModel = viewModel()

        viewModel.missed.skip("Strength")
        assertThat(viewModel.uiState.value.scheduleWriteFailed).isFalse()
        write.complete(false)
        assertThat(viewModel.uiState.value.scheduleWriteFailed).isTrue()

        viewModel.writeFailureShown()
        assertThat(viewModel.uiState.value.scheduleWriteFailed).isFalse()
        viewModel.missed.undo(1)
        assertThat(viewModel.uiState.value.scheduleWriteFailed).isTrue()
    }

    private fun missed(
        name: String,
        planOrder: Int = 0,
    ): ProjectionEntry.Session =
        projectedSession(name, HOME_TODAY.minusDays(1), status = SessionStatus.MISSED, planOrder = planOrder)
            .let { session ->
                // Both sessions are on the same day of the plan.
                session.copy(occurrence = session.occurrence.copy(slot = session.occurrence.slot.copy(dayId = "day")))
            }

    private fun viewModel() = newHomeViewModel(scope = scope, schedule = schedule)
}
