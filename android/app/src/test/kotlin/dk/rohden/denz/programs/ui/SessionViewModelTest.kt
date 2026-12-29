package dk.rohden.denz.programs.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import dk.rohden.denz.R
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.blockRow
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import dk.rohden.denz.testing.setRow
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
import java.util.Locale

/** The editing of the blocks of a session, read back from storage. */
@RunWith(RobolectricTestRunner::class)
class SessionViewModelTest {
    private val data = MasterDataFixture()
    private val harness = ViewModelHarness(data)
    private var models = 0

    @Before
    fun program() {
        data.seed()
        data.useWeightUnit(WeightUnit.KG)
        data.insert(programRow("p", "Split"))
        data.insertPhases(phaseRow("ph", "p"))
        data.insertDays(dayRow("d", "p", "ph"))
        data.insertSessions(sessionRow("push", "p", "d", name = "Push"))
        data.addChestExercise("press", "Press")
        data.insertBlocks(blockRow("b", "p", "push", "press"))
        data.insertSets(*Array(3) { setRow("s$it", "p", "b", it) })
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
        viewModel.formatIn(Locale.US)
        viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
        viewModel.session("push").onEach { }.launchIn(viewModel.viewModelScope)
        harness.awaitTrue { viewModel.session("push").value.loaded }
        return viewModel
    }

    private fun ProgramEditorViewModel.state() = session("push").value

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
                .single()
                .blocks
        }

    private fun storedSets() = stored().single().sets

    private fun ProgramEditorViewModel.open(field: InlineField) {
        callbacks.blocks.onInlineOpen("b", field)
        harness.awaitTrue { state().inline?.field == field }
    }

    private fun ProgramEditorViewModel.type(
        field: InlineField,
        text: String,
    ) {
        open(field)
        callbacks.blocks.onInlineChange(text)
    }

    @Test
    fun threeByEightBecomesFourByTen() {
        val viewModel = viewModel()

        viewModel.type(InlineField.SETS, "4")
        viewModel.type(InlineField.REPS, "10")
        viewModel.callbacks.blocks.onInlineClose()

        assertThat(storedSets().map { it.reps to it.weightKg }).containsExactly(
            10 to 60.0,
            10 to 60.0,
            10 to 60.0,
            10 to 60.0,
        )
    }

    @Test
    fun aNumberOnTheWayToALargerOneTakesNoSetAway() {
        val viewModel = viewModel()

        viewModel.type(InlineField.SETS, "1")
        viewModel.callbacks.blocks.onInlineChange("12")
        viewModel.callbacks.blocks.onInlineClose()

        assertThat(storedSets().size).isEqualTo(12)
        assertThat(storedSets().take(3).map { it.id }).containsExactly("s0", "s1", "s2")
    }

    @Test
    fun aValueThatIsNotValidShowsItsErrorAndIsNotStored() {
        val viewModel = viewModel()

        for (text in listOf("0", "1001", "")) {
            viewModel.type(InlineField.REPS, text)
            harness.awaitTrue { viewModel.state().inline?.text == text }
            assertThat(viewModel.state().inline?.error).isNotNull()
        }
        viewModel.callbacks.blocks.onInlineClose()

        assertThat(storedSets().map { it.reps }).containsExactly(8, 8, 8)
    }

    @Test
    fun aStepOfTheWeightIsTheIncrementOfTheEquipment() {
        val viewModel = viewModel()

        viewModel.open(InlineField.WEIGHT)
        viewModel.callbacks.blocks.onInlineStep(1)
        harness.awaitTrue { viewModel.state().inline?.text == "62.5" }
        viewModel.callbacks.blocks.onInlineClose()

        assertThat(storedSets().map { it.weightKg }).containsExactly(62.5, 62.5, 62.5)
    }

    @Test
    fun aTypedValueSurvivesProcessDeath() {
        val savedState = handle()
        val viewModel = viewModel(savedState)
        viewModel.type(InlineField.WEIGHT, "70")
        val saved = savedState.keys().associateWith { savedState.get<Any>(it) }

        val restored = viewModel(SavedStateHandle(saved))

        harness.awaitTrue { restored.state().inline?.text == "70" }
        assertThat(restored.state().inline?.field).isEqualTo(InlineField.WEIGHT)
        assertThat(storedSets().map { it.weightKg }).containsExactly(70.0, 70.0, 70.0)
    }

    @Test
    fun aNewerChangeReplacesTheUndoOfAnEarlierOne() {
        val viewModel = viewModel()

        viewModel.callbacks.blocks.onDuplicate("b")
        harness.awaitTrue { viewModel.state().blocks.size == 2 }
        assertThat(viewModel.state().undo?.message).isEqualTo(R.string.program_item_duplicated)
        viewModel.callbacks.blocks.onRemove("b")
        harness.awaitTrue { viewModel.state().blocks.size == 1 }
        val undo = checkNotNull(viewModel.state().undo)
        assertThat(undo.message).isEqualTo(R.string.program_item_removed)
        viewModel.callbacks.onUndo(undo.id)
        harness.awaitTrue { viewModel.state().blocks.size == 2 }

        assertThat(viewModel.state().undo).isNull()
        assertThat(stored().first().id).isEqualTo("b")
        assertThat(stored().size).isEqualTo(2)
    }

    @Test
    fun aReorderIsUndone() {
        data.insertBlocks(blockRow("c", "p", "push", "press", position = 1))
        data.insertSets(setRow("t", "p", "c"))
        val viewModel = viewModel()

        viewModel.callbacks.blocks.onReorder("c", listOf("c", "b"))
        harness.awaitTrue { viewModel.state().blocks.map { it.id } == listOf("c", "b") }
        viewModel.callbacks.onUndo(checkNotNull(viewModel.state().undo).id)
        harness.awaitTrue { viewModel.state().blocks.map { it.id } == listOf("b", "c") }

        assertThat(stored().map { it.id }).containsExactly("b", "c")
    }
}
