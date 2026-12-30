package dk.rohden.denz.programs.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import dk.rohden.denz.R
import dk.rohden.denz.data.schedule.ScheduleDay
import dk.rohden.denz.data.schedule.ScheduleSnapshot
import dk.rohden.denz.data.schedule.ScheduleSource
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.domain.schedule.ProgramRun
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.domain.schedule.ScheduleIntent
import dk.rohden.denz.domain.schedule.SchedulePhaseAction
import dk.rohden.denz.schedule.ui.ScheduleActionHandler
import dk.rohden.denz.schedule.ui.ScheduleActionReceipt
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.testWording
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Optional

/** Which undo offer the program screen shows when both its plan and a schedule have one. */
@RunWith(RobolectricTestRunner::class)
class ProgramScheduleUndoTest {
    private val data = MasterDataFixture()
    private val harness = ViewModelHarness(data)
    private val schedule = FakeScheduleActions()

    @After
    fun close() {
        harness.close()
        data.close()
    }

    @Test
    fun anOfferForAnotherProgramsScheduleIsNotShown() {
        val editor = editor()

        schedule.offer(1, "running")
        harness.runCurrent()

        assertThat(editor.uiState.value.schedule.undoPrompt).isNull()

        schedule.offer(2, "strength")
        harness.awaitTrue {
            editor.uiState.value.schedule.undoPrompt
                ?.id == 2L
        }
    }

    @Test
    fun aNewerPlanEditReplacesTheOlderScheduleOffer() {
        val editor = editor()
        schedule.offer(1, "strength")
        harness.awaitTrue {
            editor.uiState.value.schedule.undoPrompt
                ?.id == 1L
        }

        editor.callbacks.days.onDelete("second")
        harness.awaitTrue { editor.uiState.value.undo != null && editor.uiState.value.schedule.undoPrompt == null }

        assertThat(editor.uiState.value.undo).isNotNull()
        assertThat(schedule.dismissed).containsExactly(1L)
        assertThat(schedule.undoPrompt.value).isEqualTo(null)
    }

    @Test
    fun theUndoOfAPlanEditIsDismissedOnlyByAScheduleActionThatWasApplied() {
        val today = LocalDate.of(2027, 1, 4)
        val run = ProgramRun("run", "strength", Instant.EPOCH, today)
        val projection = Projection("strength", "Strength", run, emptyList(), "base", null, false)
        val editor =
            editor(
                object : ScheduleSource {
                    override fun observeProjections(horizonDays: Long) =
                        flowOf(ScheduleSnapshot(ScheduleDay(today, ZoneOffset.UTC), listOf(projection)))
                },
            )
        editor.callbacks.days.onDelete("second")
        harness.awaitTrue { editor.uiState.value.undo != null && editor.uiState.value.schedule.currentPhaseId != null }

        editor.callbacks.onScheduleAction("base", SchedulePhaseAction.END)
        harness.runCurrent()

        assertThat(schedule.intents).containsExactly(ScheduleIntent.EndPhase("base"))
        assertThat(editor.uiState.value.undo).isNotNull()

        schedule.receipt =
            ScheduleActionReceipt(UndoPrompt(1, R.string.schedule_applied_end_phase, ""), CompletableDeferred(true))
        editor.callbacks.onScheduleAction("base", SchedulePhaseAction.END)

        harness.awaitTrue { editor.uiState.value.undo == null }
    }

    private fun editor(source: ScheduleSource? = null): ProgramEditorViewModel {
        data.insert(programRow("strength", "Strength"))
        data.insertPhases(phaseRow("base", "strength"))
        data.insertDays(dayRow("first", "strength", "base", position = 0))
        data.insertDays(dayRow("second", "strength", "base", position = 1))
        val viewModel =
            harness.register(
                "program",
                ProgramEditorViewModel(
                    data.programRepository,
                    data.planWriter,
                    data.recoveryInputsReader,
                    SavedStateHandle(mapOf("programId" to "strength")),
                    Dispatchers.Default,
                    data.ids,
                    data.gymSupport,
                    data.planSharing,
                    testWording(),
                    data.localUserEdits,
                    clock = Clock.systemUTC(),
                    applicationScope = data.scope,
                    scheduleSource = Optional.ofNullable(source),
                    scheduleActions = Optional.of(schedule),
                ),
            )
        viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
        harness.awaitTrue { viewModel.uiState.value.loaded }
        return viewModel
    }

    private class FakeScheduleActions : ScheduleActionHandler {
        override val undoPrompt = MutableStateFlow<UndoPrompt?>(null)
        private val programs = mutableMapOf<Long, String>()
        val dismissed = mutableListOf<Long>()
        val intents = mutableListOf<ScheduleIntent>()
        var receipt: ScheduleActionReceipt? = null

        fun offer(
            id: Long,
            programId: String,
        ) {
            programs[id] = programId
            undoPrompt.value = UndoPrompt(id, R.string.schedule_applied_push, "")
        }

        override fun apply(
            projection: Projection,
            intent: ScheduleIntent,
            today: LocalDate,
        ): ScheduleActionReceipt? {
            intents += intent
            return receipt
        }

        override fun undo(promptId: Long): Deferred<Boolean>? = null

        override fun programOf(promptId: Long) = programs[promptId]

        override fun dismiss(promptId: Long) {
            dismissed += promptId
            if (undoPrompt.value?.id == promptId) undoPrompt.value = null
        }
    }
}
