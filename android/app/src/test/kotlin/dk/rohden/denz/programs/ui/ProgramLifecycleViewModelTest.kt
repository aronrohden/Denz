package dk.rohden.denz.programs.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import dk.rohden.denz.R
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.insertPlanned
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.testWording
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.LocalDate

/** The lifecycle actions of the program screen, and copy, delete and undo on the Programs tab. */
@RunWith(RobolectricTestRunner::class)
class ProgramLifecycleViewModelTest {
    private val data = MasterDataFixture()
    private val harness = ViewModelHarness(data)
    private var models = 0

    @After
    fun close() {
        harness.close()
        data.close()
    }

    private fun list(): ProgramsViewModel {
        val viewModel =
            harness.register(
                "programs-${models++}",
                ProgramsViewModel(
                    data.programRepository,
                    data.planWriter,
                    SavedStateHandle(),
                    Dispatchers.Default,
                    data.planSharing,
                    data.clock,
                ),
            )
        viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
        harness.awaitTrue { viewModel.uiState.value.loaded }
        return viewModel
    }

    private fun editor(id: String): ProgramEditorViewModel {
        val viewModel =
            harness.register(
                "program-${models++}",
                ProgramEditorViewModel(
                    data.programRepository,
                    data.planWriter,
                    data.recoveryInputsReader,
                    SavedStateHandle(mapOf("programId" to id)),
                    Dispatchers.Default,
                    data.ids,
                    data.gymSupport,
                    data.planSharing,
                    testWording(),
                    data.localUserEdits,
                    clock = Clock.systemUTC(),
                    applicationScope = data.scope,
                ),
            )
        viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
        harness.awaitTrue { viewModel.uiState.value.loaded }
        return viewModel
    }

    private fun ProgramsViewModel.names(group: ProgramGroup) =
        uiState.value.sections
            .firstOrNull { it.group == group }
            ?.rows
            ?.map { it.name }
            .orEmpty()

    @Test
    fun startMakesTheDraftActiveAndRegroupsIt() {
        data.insert(programRow("strength", "Strength"))
        val list = list()
        val editor = editor("strength")
        assertThat(editor.uiState.value.action).isEqualTo(ProgramAction.START)

        val startDay = LocalDate.of(2026, 12, 21)
        editor.callbacks.onStartWithDate(startDay)

        harness.awaitTrue { editor.uiState.value.action == null }
        harness.awaitTrue { list.names(ProgramGroup.ACTIVE) == listOf("Strength") }
        assertThat(data.programRow("strength")!!.lifecycle).isEqualTo("active")
        assertThat(
            runBlocking {
                data.database
                    .programRunDao()
                    .findLiveForProgram("strength")
                    .single()
                    .startDay
            },
        ).isEqualTo(startDay.toEpochDay())
        assertThat(editor.uiState.value.message).isNull()
    }

    @Test
    fun restartMakesTheCompletedProgramActive() {
        data.insert(programRow("base", "Base 2025", "completed"))
        val editor = editor("base")
        assertThat(editor.uiState.value.action).isEqualTo(ProgramAction.RESTART)

        val startDay = LocalDate.of(2026, 12, 22)
        editor.callbacks.onRestartWithDate(startDay)

        harness.awaitTrue { editor.uiState.value.action == null }
        assertThat(data.programRow("base")!!.lifecycle).isEqualTo("active")
        assertThat(
            runBlocking {
                data.database
                    .programRunDao()
                    .findLiveForProgram("base")
                    .single()
                    .startDay
            },
        ).isEqualTo(startDay.toEpochDay())
    }

    @Test
    fun aStartThatCannotBeStoredSaysSo() {
        data.insert(programRow("r", "Running"))
        val editor = editor("r")
        data.database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_programs BEFORE UPDATE ON program BEGIN SELECT RAISE(ABORT, 'full'); END",
        )

        editor.callbacks.onStart()

        harness.awaitTrue { editor.uiState.value.message != null }
        assertThat(
            editor.uiState.value.message!!
                .message,
        ).isEqualTo(R.string.program_save_failed)
        assertThat(editor.uiState.value.action).isEqualTo(ProgramAction.START)
    }

    @Test
    fun aDeleteCanBeUndoneOnce() {
        data.insertPlanned()
        val list = list()

        list.actions.delete("strength")

        harness.awaitTrue {
            list.uiState.value.undo != null &&
                list.uiState.value.sections
                    .isEmpty()
        }
        val prompt = list.uiState.value.undo!!
        assertThat(prompt.message).isEqualTo(R.string.item_deleted)
        assertThat(prompt.subject).isEqualTo("Strength")

        list.actions.undoDelete(prompt.id)

        harness.awaitTrue { list.names(ProgramGroup.ACTIVE) == listOf("Strength") }
        data.awaitWrites()
        assertThat(data.programRow("strength")!!.deletedAt).isNull()
        assertThat(list.uiState.value.undo).isNull()
    }

    @Test
    fun aDismissedPromptLeavesTheProgramDeleted() {
        data.insert(programRow("r", "Running"))
        val list = list()
        list.actions.delete("r")
        harness.awaitTrue { list.uiState.value.undo != null }
        val prompt = list.uiState.value.undo!!

        list.actions.dismiss(prompt.id)
        list.actions.undoDelete(prompt.id)
        harness.settle()

        harness.awaitTrue { list.uiState.value.undo == null }
        assertThat(data.programRow("r")!!.deletedAt).isNotNull()
    }

    @Test
    fun aCopyIsListedUnderDraftsAndOpensOnlyWhenAskedFromItsSource() {
        data.insertPlanned()
        val list = list()

        list.actions.copy("strength")

        harness.awaitTrue { list.names(ProgramGroup.DRAFTS) == listOf("Strength (copy)") }
        assertThat(list.uiState.value.openProgramId).isNull()

        list.actions.copyAndOpen("strength")

        harness.awaitTrue { list.uiState.value.openProgramId != null }
        assertThat(data.programRow(list.uiState.value.openProgramId!!)!!.name).isEqualTo("Strength (copy)")
        assertThat(list.names(ProgramGroup.ACTIVE)).containsExactly("Strength")
    }

    @Test
    fun aCopyThatCannotBeStoredSaysSo() {
        data.insert(programRow("r", "Running"))
        val list = list()
        data.database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_programs BEFORE INSERT ON program BEGIN SELECT RAISE(ABORT, 'full'); END",
        )

        list.actions.copy("r")

        harness.awaitTrue { list.uiState.value.message != null }
        assertThat(list.names(ProgramGroup.DRAFTS)).containsExactly("Running")
        list.actions.dismiss(
            list.uiState.value.message!!
                .id,
        )
        harness.awaitTrue { list.uiState.value.message == null }
        assertThat(list.names(ProgramGroup.ACTIVE)).isEmpty()
    }
}
