package dk.rohden.denz.programs.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import assertk.assertThat
import assertk.assertions.hasSize
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import dk.rohden.denz.domain.program.TargetField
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

/** Stored rows that break the rules, as storage, a file or sync can bring them. */
@RunWith(RobolectricTestRunner::class)
class UntrustedPlanTest {
    private val data = MasterDataFixture()
    private val harness = ViewModelHarness(data)

    @Before
    fun seed() {
        data.seed()
        data.useWeightUnit(WeightUnit.KG)
        data.addChestExercise("press", "Press")
    }

    @After
    fun close() {
        harness.close()
        data.close()
    }

    private fun viewModel(): ProgramEditorViewModel {
        val viewModel =
            harness.register(
                "program",
                ProgramEditorViewModel(
                    data.programRepository,
                    data.planWriter,
                    data.recoveryInputsReader,
                    SavedStateHandle(mapOf("programId" to "p")),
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
        harness.awaitTrue { viewModel.uiState.value.loaded }
        return viewModel
    }

    @Test
    fun partsOverTheLimitsAreShownButNothingMoreCanBeAdded() {
        data.insert(programRow("p", "Split"))
        data.insertPhases(*Array(21) { phaseRow("ph$it", "p", it) })
        data.insertDays(*Array(61) { dayRow("d$it", "p", "ph0", it) })
        data.insertSessions(*Array(6) { sessionRow("s$it", "p", "d0", it) })
        data.insertBlocks(*Array(41) { blockRow("b$it", "p", "s0", "press", it) })
        data.insertSets(*Array(51) { setRow("x$it", "p", "b0", it) })

        val viewModel = viewModel()
        viewModel.session("s0").onEach { }.launchIn(viewModel.viewModelScope)
        viewModel.block("b0").onEach { }.launchIn(viewModel.viewModelScope)
        harness.awaitTrue { viewModel.session("s0").value.loaded && viewModel.block("b0").value.loaded }

        val program = viewModel.uiState.value
        assertThat(program.timeline).hasSize(21)
        assertThat(program.canAddPhase).isFalse()
        val days = program.items.filterIsInstance<ProgramItem.Day>().filter { it.phaseId == "ph0" }
        assertThat(days).hasSize(61)
        assertThat(program.items.filterIsInstance<ProgramItem.AddDay>().none { it.phaseId == "ph0" })
            .isEqualTo(true)
        assertThat(days.first().sessions).hasSize(6)
        assertThat(days.first().canAddSession).isFalse()
        val session = viewModel.session("s0").value
        assertThat(session.blocks).hasSize(41)
        assertThat(session.canAddBlock).isFalse()
        val block = viewModel.block("b0").value
        assertThat(block.setCount).isEqualTo(51)
        assertThat(block.canAddSet).isFalse()
    }

    @Test
    fun overLongNamesAreCutAndValuesOutOfRangeAreShownAsStored() {
        val long = "n".repeat(100)
        data.insert(programRow("p", long, "of_a_newer_version"))
        data.insertPhases(phaseRow("ph0", "p", 0, long), phaseRow("ph1", "p", 1))
        data.insertDays(dayRow("d", "p", "ph0"))
        data.insertSessions(sessionRow("s", "p", "d", name = long))
        data.insertBlocks(blockRow("b", "p", "s", "press"))
        data.insertSets(setRow("x", "p", "b").copy(reps = 5_000, weightKg = 4_000.0))

        val viewModel = viewModel()
        viewModel.session("s").onEach { }.launchIn(viewModel.viewModelScope)
        viewModel.block("b").onEach { }.launchIn(viewModel.viewModelScope)
        harness.awaitTrue { viewModel.session("s").value.loaded && viewModel.block("b").value.loaded }

        val program = viewModel.uiState.value
        assertThat(program.title).isEqualTo("n".repeat(60) + "\u2026")
        assertThat(program.timeline.first().name).isEqualTo("n".repeat(40) + "\u2026")
        assertThat(viewModel.session("s").value.name).isEqualTo("n".repeat(40) + "\u2026")
        // A lifecycle of a newer version offers neither Start nor Restart.
        assertThat(program.action).isNull()
        val targets = checkNotNull(viewModel.block("b").value.shared).targets
        assertThat(targets.single { it.field == TargetField.REPS }.text).isEqualTo("5000")
        assertThat(targets.single { it.field == TargetField.WEIGHT }.text).isEqualTo("4000")
        data.awaitWrites()
        assertThat(checkNotNull(data.programRow("p")).name).isEqualTo(long)
    }
}
