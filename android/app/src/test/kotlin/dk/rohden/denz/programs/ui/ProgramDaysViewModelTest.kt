package dk.rohden.denz.programs.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import dk.rohden.denz.R
import dk.rohden.denz.domain.exercise.NameError
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import dk.rohden.denz.testing.testWording
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock

@RunWith(RobolectricTestRunner::class)
class ProgramDaysViewModelTest {
    private val data = MasterDataFixture()
    private val harness = ViewModelHarness(data)
    private var models = 0

    @Before
    fun program() {
        data.insert(programRow("p", "Split"))
        data.insertPhases(phaseRow("ph", "p"))
        data.insertDays(dayRow("d", "p", "ph"))
        data.insertSessions(sessionRow("run", "p", "d", name = "Run"))
    }

    @After
    fun close() {
        harness.close()
        data.close()
    }

    private fun handle() = SavedStateHandle(mapOf("programId" to "p"))

    private fun viewModel(savedState: SavedStateHandle = handle()): ProgramEditorViewModel {
        val viewModel =
            harness.register(
                "program-${models++}",
                ProgramEditorViewModel(
                    data.programRepository,
                    data.planWriter,
                    data.recoveryInputsReader,
                    savedState,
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

    private fun ProgramEditorViewModel.day() =
        uiState.value.items
            .filterIsInstance<ProgramItem.Day>()
            .single()

    private fun ProgramEditorViewModel.sessions() = day().sessions

    private fun stored() =
        run {
            harness.settle()
            data
                .storedPlan()
                .phases
                .single()
                .days
                .single()
                .sessions
        }

    private fun ProgramEditorViewModel.add(count: Int) {
        repeat(count) {
            val before = sessions().size
            callbacks.sessions.onAdd("d")
            harness.awaitTrue { sessions().size == before + 1 }
        }
    }

    @Test
    fun aDayTakesFiveSessionsAndNoMore() {
        val viewModel = viewModel()

        viewModel.add(4)
        viewModel.callbacks.sessions.onAdd("d")

        assertThat(viewModel.day().canAddSession).isFalse()
        assertThat(viewModel.sessions().map { it.canDuplicate }.distinct()).containsExactly(false)
        assertThat(stored().size).isEqualTo(5)
        assertThat(stored().first().name).isEqualTo("Run")
    }

    @Test
    fun theOnlySessionStays() {
        val viewModel = viewModel()

        viewModel.callbacks.sessions.onDelete("run")

        assertThat(viewModel.sessions().single().canDelete).isFalse()
        assertThat(viewModel.uiState.value.undo).isNull()
        assertThat(stored().map { it.id }).containsExactly("run")
    }

    @Test
    fun aTimeIsSetAndClearedWithoutChangingTheOrder() {
        val viewModel = viewModel()
        viewModel.add(1)
        val added = viewModel.sessions()[1].id

        viewModel.callbacks.sessions.onTimeOpen(added)
        harness.awaitTrue { viewModel.uiState.value.time != null }
        viewModel.callbacks.sessions.onTimeChange(added, 420)
        harness.awaitTrue { viewModel.uiState.value.time == null }
        awaitStoredTime(added, 420)

        assertThat(stored().map { it.timeOfDayMinutes }).containsExactly(null, 420)
        assertThat(stored().map { it.id }).containsExactly("run", added)

        viewModel.callbacks.sessions.onTimeChange(added, null)
        awaitStoredTime(added, null)

        assertThat(stored().map { it.timeOfDayMinutes }).containsExactly(null, null)
    }

    private fun awaitStoredTime(
        sessionId: String,
        expected: Int?,
    ) {
        harness.awaitTrue {
            data
                .storedPlan()
                .phases
                .single()
                .days
                .single()
                .sessions
                .single { it.id == sessionId }
                .timeOfDayMinutes == expected
        }
    }

    @Test
    fun aDuplicateOfASessionIsOfferedBack() {
        val viewModel = viewModel()

        viewModel.callbacks.sessions.onDuplicate("run")
        harness.awaitTrue { viewModel.sessions().size == 2 }
        val undo = checkNotNull(viewModel.uiState.value.undo)
        assertThat(undo.message).isEqualTo(R.string.program_item_duplicated)
        assertThat(undo.name).isEqualTo("Run")

        viewModel.callbacks.onUndo(undo.id)
        harness.awaitTrue { viewModel.sessions().size == 1 }

        assertThat(stored().map { it.id }).containsExactly("run")
    }

    @Test
    fun aNameThatIsTypedShowsAtOnceAndOneThatIsTooLongShowsWhy() {
        val viewModel = viewModel()
        viewModel.callbacks.sessions.onRenameOpen("run")
        harness.awaitTrue { viewModel.uiState.value.rename != null }

        viewModel.callbacks.sessions.onNameChange("Intervals")
        harness.awaitTrue { viewModel.sessions().single().name == "Intervals" }
        assertThat(stored().single().name).isEqualTo("Intervals")

        viewModel.callbacks.sessions.onNameChange("a".repeat(41))
        harness.awaitTrue {
            viewModel.uiState.value.rename
                ?.nameError != null
        }
        assertThat(
            viewModel.uiState.value.rename
                ?.nameError,
        ).isEqualTo(NameError.TOO_LONG)
        assertThat(stored().single().name).isEqualTo("Intervals")
    }

    @Test
    fun anOpenSheetAndWhatIsTypedInItComeBackAfterProcessDeath() {
        val saved = handle()
        val viewModel = viewModel(saved)
        viewModel.callbacks.sessions.onRenameOpen("run")
        viewModel.callbacks.sessions.onNameChange("Inter")

        val restored = viewModel(SavedStateHandle(saved.keys().associateWith { saved.get<Any>(it) }))
        harness.awaitTrue { restored.uiState.value.rename != null }

        assertThat(
            restored.uiState.value.rename
                ?.name,
        ).isNotNull().isEqualTo("Inter")
        assertThat(stored().single().name).isEqualTo("Inter")
    }
}
