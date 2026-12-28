package dk.rohden.denz.programs.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNull
import dk.rohden.denz.data.program.PlanEditing
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.block
import dk.rohden.denz.domain.program.session
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.recovery.ui.RecoveryPillModel
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.blockRow
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import dk.rohden.denz.testing.testWording
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock

@RunWith(RobolectricTestRunner::class)
@OptIn(ExperimentalCoroutinesApi::class)
class RecoveryProgramRecoveryViewModelTest {
    private val data = MasterDataFixture()
    private val harness = ViewModelHarness(data)
    private var models = 0

    @Before
    fun program() {
        data.seed()
        data.addChestExercise("press", "Chest Press")
        data.insert(programRow("p", "Strength"))
        data.insertPhases(phaseRow("phase", "p"))
        data.insertDays(
            dayRow("day-1", "p", "phase"),
            dayRow("day-2", "p", "phase", 1),
            dayRow("day-3", "p", "phase", 2, rest = true),
        )
        data.insertSessions(
            sessionRow("upper", "p", "day-1", name = "Upper"),
            sessionRow("push", "p", "day-2", name = "Push"),
        )
        data.insertBlocks(
            blockRow("upper-block", "p", "upper", "press"),
            blockRow("push-block", "p", "push", "press"),
        )
    }

    @After
    fun close() {
        harness.close()
        data.close()
    }

    @Test
    fun swappingAnExerciseThatKeepsAnExistingConflictIsStillAllowedInRefuseMode() =
        runBlocking<Unit> {
            data.addChestExercise("pushup", "Push-Up")
            data.preferences.setRecoveryMode(RecoveryMode.REFUSE)
            data.awaitWrites()
            val recording = RecordingPlanEditing(data.planWriter)
            val viewModel = viewModel(recording)
            viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
            harness.awaitTrue { viewModel.uiState.value.loaded && viewModel.uiState.value.recoveryCount == 1 }

            viewModel.callbacks.blocks.onSwap("push-block", "pushup", "pushup-option")

            harness.awaitTrue { data.storedPlan().block("push-block")?.exerciseId == "pushup" }
            assertThat(viewModel.uiState.value.refusal).isNull()
            assertThat(viewModel.uiState.value.recoveryCount).isEqualTo(1)
            assertThat(recording.writes.single()).isInstanceOf(PlanEdit.SwapExercise::class)
        }

    @Test
    fun editorShowsRecoveryForUnknownPhaseLengthAndInvalidSessionTime() =
        runBlocking<Unit> {
            data.database.openHelper.writableDatabase.execSQL(
                "UPDATE program_phase SET length_kind = ?, repeat_count = NULL WHERE id = ?",
                arrayOf<Any>("future-length", "phase"),
            )
            data.database.openHelper.writableDatabase.execSQL(
                "UPDATE program_session SET time_of_day_minutes = ? WHERE id = ?",
                arrayOf<Any>(24 * 60, "upper"),
            )
            val stored = checkNotNull(data.programRepository.observeTree("p").first())
            assertThat(stored.phases.single().length).isEqualTo(PhaseLength.Unknown("future-length"))
            assertThat(stored.session("upper")?.timeOfDayMinutes).isEqualTo(24 * 60)

            val viewModel = viewModel()
            viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
            val session = viewModel.session("upper")
            session.onEach { }.launchIn(viewModel.viewModelScope)
            harness.awaitTrue { viewModel.uiState.value.loaded && viewModel.uiState.value.recoveryCount == 1 }

            assertThat(
                viewModel.uiState.value
                    .sessionPill("push")
                    ?.elapsedHours,
            ).isEqualTo(24)
            assertThat(session.value.timeOfDayMinutes).isNull()
        }

    private fun viewModel(editing: PlanEditing = data.planWriter): ProgramEditorViewModel =
        harness.register(
            "recovery-validation-${models++}",
            ProgramEditorViewModel(
                data.programRepository,
                editing,
                data.recoveryInputsReader,
                SavedStateHandle(mapOf("programId" to "p")),
                UnconfinedTestDispatcher(),
                data.ids,
                data.gymSupport,
                data.planSharing,
                testWording(),
                data.localUserEdits,
                clock = Clock.systemUTC(),
            ),
        )

    private fun ProgramUiState.sessionPill(sessionId: String): RecoveryPillModel? =
        items
            .filterIsInstance<ProgramItem.Day>()
            .flatMap { it.sessions }
            .single { it.id == sessionId }
            .recoveryPill

    private class RecordingPlanEditing(
        private val delegate: PlanEditing,
    ) : PlanEditing by delegate {
        val writes = mutableListOf<PlanEdit>()

        override fun write(
            programId: String,
            edit: PlanEdit,
        ): Deferred<Boolean> {
            writes += edit
            return delegate.write(programId, edit)
        }
    }
}
