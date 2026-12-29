package dk.rohden.denz.programs.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.R
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.TargetField
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.MasterDataFixture.Companion.optionId
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.blockRow
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.gymEquipmentRow
import dk.rohden.denz.testing.gymRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import dk.rohden.denz.testing.setRow
import dk.rohden.denz.testing.testWording
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.util.Locale
import kotlin.time.Duration.Companion.seconds

/** The block editor's changes and the program's gym support, read back from storage. */
@RunWith(RobolectricTestRunner::class)
class BlockEditorViewModelTest {
    private val data = MasterDataFixture()
    private val harness = ViewModelHarness(data)
    private val barbell = optionId("chest_press", "barbell", "total_incl_bar")
    private var models = 0

    @Before
    fun program() {
        data.seed()
        data.useWeightUnit(WeightUnit.KG)
        data.insert(programRow("p", "Split"))
        data.insertPhases(phaseRow("ph", "p"))
        data.insertDays(dayRow("d", "p", "ph"))
        data.insertSessions(sessionRow("push", "p", "d", name = "Push"))
        data.insertBlocks(blockRow("b", "p", "push", exerciseId("chest_press")).copy(optionId = barbell))
        data.insertSets(*Array(3) { setRow("s$it", "p", "b", it) })
    }

    @After
    fun close() {
        harness.close()
        data.close()
    }

    private fun viewModel(savedState: SavedStateHandle = SavedStateHandle(mapOf("programId" to "p"))) =
        harness
            .register(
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
            ).also { viewModel ->
                viewModel.formatIn(Locale.US)
                viewModel.block("b").onEach { }.launchIn(viewModel.viewModelScope)
                harness.awaitTrue { viewModel.block("b").value.loaded }
            }

    private fun ProgramEditorViewModel.state() = block("b").value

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
                .single { it.id == "b" }
        }

    private fun type(
        viewModel: ProgramEditorViewModel,
        setId: String?,
        field: TargetField,
        text: String,
    ) {
        viewModel.callbacks.editor.onType(SetFieldRef("b", setId, field), text)
        harness.runCurrent()
    }

    private fun ProgramEditorViewModel.undo() {
        harness.awaitTrue { state().undo != null }
        callbacks.onUndo(checkNotNull(state().undo).id)
    }

    @Test
    fun aValueInTheSharedRowIsWrittenToEveryWorkingSet() {
        val viewModel = viewModel()

        type(viewModel, null, TargetField.WEIGHT, "62.5")

        assertThat(stored().sets.map { it.weightKg }).containsExactly(62.5, 62.5, 62.5)
    }

    @Test
    fun anInvalidValueShowsWhyAndIsNotStored() {
        val viewModel = viewModel()

        type(viewModel, null, TargetField.REPS, "1001")

        harness.awaitTrue {
            viewModel
                .state()
                .shared
                ?.targets
                ?.first()
                ?.error != null
        }
        assertThat(stored().sets.map { it.reps }).containsExactly(8, 8, 8)
    }

    @Test
    fun anEmptyTargetPlansNothing() {
        val viewModel = viewModel()

        type(viewModel, null, TargetField.WEIGHT, "")

        val sets = stored().sets
        assertThat(sets.map { it.weightKg }).containsExactly(null, null, null)
        assertThat(sets.map { it.reps }).containsExactly(8, 8, 8)
    }

    @Test
    fun sameForAllTakesTheFirstSetsValuesAndUndoBringsThePyramidBack() {
        val viewModel = viewModel()
        viewModel.callbacks.editor.onCustomise("b")
        viewModel.callbacks.editor.onAddSet("b")
        assertThat(stored().sets.size).isEqualTo(4)
        harness.awaitTrue { viewModel.state().working.size == 4 }
        val ids = viewModel.state().working.map { it.setId }
        val pyramid = listOf("10" to "60", "8" to "65", "8" to "65", "6" to "70")
        ids.zip(pyramid).forEach { (id, target) ->
            type(viewModel, id, TargetField.REPS, target.first)
            type(viewModel, id, TargetField.WEIGHT, target.second)
        }
        assertThat(stored().sets.map { it.reps to it.weightKg })
            .containsExactly(10 to 60.0, 8 to 65.0, 8 to 65.0, 6 to 70.0)

        viewModel.callbacks.editor.onSameForAll("b")

        val equal = stored()
        assertThat(equal.customised).isFalse()
        assertThat(equal.sets.map { it.reps to it.weightKg }).containsExactly(*Array(4) { 10 to 60.0 })
        harness.awaitTrue { viewModel.state().undo?.message == R.string.program_item_same_for_all }

        viewModel.undo()

        val restored = stored()
        assertThat(restored.customised).isTrue()
        assertThat(restored.sets.map { it.reps to it.weightKg })
            .containsExactly(10 to 60.0, 8 to 65.0, 8 to 65.0, 6 to 70.0)
    }

    @Test
    fun anAddedSetCopiesTheLastOne() {
        val viewModel = viewModel()
        viewModel.callbacks.editor.onCustomise("b")
        harness.awaitTrue { viewModel.state().working.size == 3 }
        type(viewModel, "s2", TargetField.REPS, "6")
        viewModel.callbacks.editor.onCooldown("b", "s2", 180)

        viewModel.callbacks.editor.onAddSet("b")

        val added = stored().sets.last()
        assertThat(added.reps).isEqualTo(6)
        assertThat(added.weightKg).isEqualTo(60.0)
        assertThat(added.cooldownSeconds).isEqualTo(180.0)
    }

    @Test
    fun aRemovedWarmupIsBroughtBackByUndo() {
        val viewModel = viewModel()
        viewModel.callbacks.editor.onAddWarmup("b")
        harness.awaitTrue { viewModel.state().warmups.size == 1 }
        val id =
            checkNotNull(
                viewModel
                    .state()
                    .warmups
                    .single()
                    .setId,
            )

        viewModel.callbacks.editor.onRemoveSet("b", id)
        assertThat(stored().sets.map { it.id }).containsExactly("s0", "s1", "s2")
        viewModel.undo()

        assertThat(stored().sets.map { it.id }).containsExactly(id, "s0", "s1", "s2")
    }

    @Test
    fun whatWasTypedAndNotStoredIsStoredAfterProcessDeath() {
        val savedState = SavedStateHandle(mapOf("programId" to "p"))
        val viewModel = viewModel(savedState)
        type(viewModel, null, TargetField.REPS, "12")
        val saved = SavedStateHandle(savedState.keys().associateWith { savedState.get<Any>(it) })

        val restored = viewModel(saved)

        assertThat(stored().sets.map { it.reps }).containsExactly(12, 12, 12)
        assertThat(
            restored
                .state()
                .shared
                ?.targets
                ?.first()
                ?.text,
        ).isEqualTo("12")
    }

    @Test
    fun whatIsTypedIsStoredWhenTheScreenIsLeft() {
        val viewModel = viewModel()
        type(viewModel, null, TargetField.REPS, "5")
        viewModel.callbacks.editor.onNotesChange("b", "Slow")

        viewModel.flush()
        data.awaitWrites()

        val block =
            data
                .storedPlan()
                .phases
                .single()
                .days
                .single()
                .sessions
                .single()
                .blocks
                .single()
        assertThat(block.sets.map { it.reps }).containsExactly(5, 5, 5)
        assertThat(block.notes).isEqualTo("Slow")
    }

    @Test
    fun gymSupportListsEveryGymAndFollowsThePlanAndTheGyms() {
        data.insert(gymRow("c", "Central"), gymRow("h", "Home", everythingAvailable = false))
        data.insert(gymEquipmentRow("h", equipmentId("dumbbell")))
        data.insertBlocks(
            blockRow("fly", "p", "push", exerciseId("face_pull"), position = 1),
            blockRow("row", "p", "push", exerciseId("chest_press"), position = 2)
                .copy(optionId = optionId("chest_press", "dumbbell", "per_hand")),
        )
        val viewModel = viewModel()
        val dumbbellPress =
            runBlocking { data.programRepository.observeExercises().first() }
                .single { it.id == exerciseId("chest_press") }

        runBlocking {
            viewModel.uiState.test(timeout = 10.seconds) {
                suspend fun awaitGyms(vararg missing: Pair<String, List<String>>) {
                    val expected = missing.toList()
                    while (true) {
                        harness.runCurrent()
                        val state = runCatching { expectMostRecentItem() }.getOrNull()
                        if (state?.gyms?.map { it.name to it.missing } == expected) return
                        Thread.sleep(5)
                    }
                }

                awaitGyms(
                    "My gym" to emptyList(),
                    "Central" to emptyList(),
                    "Home" to listOf("Barbell", "Cable"),
                )

                // The only Cable exercise becomes a Dumbbell one.
                val dumbbell = optionId("chest_press", "dumbbell", "per_hand")
                viewModel.callbacks.blocks.onSwap("fly", dumbbellPress.id, dumbbell)
                awaitGyms("My gym" to emptyList(), "Central" to emptyList(), "Home" to listOf("Barbell"))

                data.insert(gymEquipmentRow("h", equipmentId("barbell")))
                awaitGyms("My gym" to emptyList(), "Central" to emptyList(), "Home" to emptyList())
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    @Test
    fun aMissingBlockIsReported() {
        val viewModel = viewModel()

        data.planWriter.write("p", PlanEdit.DeleteBlock("b"))

        harness.awaitTrue { viewModel.state().missing }
        assertThat(viewModel.state().name).isNull()
        assertThat(viewModel.state().loaded).isTrue()
    }

    @Test
    fun typingInASecondFieldBeforeThePauseKeepsWhatWasTypedInTheFirst() {
        val viewModel = viewModel()
        viewModel.callbacks.editor.onNotesChange("b", "Slow")

        viewModel.changeName("Renamed")
        viewModel.callbacks.editor.onNotesChange("b", "Slowly")
        viewModel.changeName("")

        assertThat(stored().notes).isEqualTo("Slowly")
        assertThat(data.programRow("p")?.name).isEqualTo("Renamed")
    }
}
