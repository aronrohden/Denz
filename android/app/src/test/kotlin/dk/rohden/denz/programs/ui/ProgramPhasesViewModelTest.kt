package dk.rohden.denz.programs.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.R
import dk.rohden.denz.domain.exercise.NameError
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.NOW
import dk.rohden.denz.testing.insertPhase
import dk.rohden.denz.testing.insertStrength
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.testWording
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ProgramPhasesViewModelTest {
    private val data = MasterDataFixture()
    private val store = ViewModelStore()
    private val scopes = mutableListOf<Job>()

    @Before
    fun main() = Dispatchers.setMain(Dispatchers.Unconfined)

    @After
    fun close() {
        store.clear()
        // A cancelled coroutine that is still on another thread comes back to the main dispatcher to finish, which
        // must not happen while that dispatcher is being reset.
        runBlocking { withTimeout(10_000) { scopes.joinAll() } }
        Dispatchers.resetMain()
        data.close()
    }

    private fun viewModel(savedState: SavedStateHandle): ProgramEditorViewModel =
        ViewModelProvider(
            store,
            viewModelFactory {
                initializer {
                    ProgramEditorViewModel(
                        data.programRepository,
                        data.planWriter,
                        data.recoveryInputsReader,
                        savedState,
                        Dispatchers.Unconfined,
                        data.ids,
                        data.gymSupport,
                        data.planSharing,
                        testWording(),
                        data.localUserEdits,
                        clock = Clock.systemUTC(),
                        applicationScope = data.scope,
                    )
                }
            },
        )["model-${scopes.size}", ProgramEditorViewModel::class.java]
            .also { scopes += it.viewModelScope.coroutineContext.job }

    private fun handle(programId: String = "strength") = SavedStateHandle(mapOf("programId" to programId))

    private fun editing(
        programId: String = "strength",
        savedState: SavedStateHandle = handle(programId),
        steps: suspend ReceiveTurbine<ProgramUiState>.(ProgramEditorViewModel, ProgramUiState) -> Unit,
    ) {
        val viewModel = viewModel(savedState)
        runBlocking {
            viewModel.uiState.test {
                steps(viewModel, await { it.loaded })
                cancelAndIgnoreRemainingEvents()
            }
        }
    }

    private suspend fun ReceiveTurbine<ProgramUiState>.await(wanted: (ProgramUiState) -> Boolean): ProgramUiState {
        while (true) {
            val state = awaitItem()
            if (wanted(state)) return state
        }
    }

    private val ProgramEditorViewModel.phases
        get() = callbacks.phases

    private fun ProgramUiState.headers() = items.filterIsInstance<ProgramItem.PhaseHeader>()

    private fun ProgramUiState.names() = headers().map { it.name }

    private fun stored() =
        run {
            data.awaitWrites()
            checkNotNull(runBlocking { data.programRepository.observeTree("strength").first() }).phases
        }

    @Test
    fun aProgramOpensOnItsCurrentPhaseWithTheOthersFolded() {
        data.insertStrength()

        editing { _, opened ->
            assertThat(opened.headers().map { it.open }).containsExactly(true, false, false)
            assertThat(opened.timeline.map { it.current }).containsExactly(true, false, false)
            assertThat(opened.items.filterIsInstance<ProgramItem.Day>().size).isEqualTo(7)
            assertThat(opened.undo).isNull()
        }
    }

    @Test
    fun theHeadersAndTheTimelineGiveEachPhaseItsLength() {
        data.insertStrength()

        editing { _, state ->
            assertThat(state.headers().map { it.days }).containsExactly(28, 21, 7)
            assertThat(state.headers().map { it.trainingDays }).containsExactly(7, 7, 7)
            assertThat(state.headers().map { it.gapDays }).containsExactly(7, 0, 0)
            assertThat(state.timeline.map { it.length })
                .containsExactly(PhaseLength.Repeat(4), PhaseLength.Repeat(3), PhaseLength.Forever)
        }
    }

    @Test
    fun whatIsOpenIsKeptOverProcessDeath() {
        data.insertStrength()
        val saved = handle()

        editing(savedState = saved) { viewModel, _ ->
            viewModel.phases.onToggle("base")
            viewModel.phases.onOpen("build")
            await { state -> state.headers().map(ProgramItem.PhaseHeader::open) == listOf(false, true, false) }
        }

        editing(savedState = SavedStateHandle(saved.keys().associateWith { saved.get<Any>(it) })) { _, state ->
            assertThat(state.headers().map { it.open }).containsExactly(false, true, false)
        }
    }

    @Test
    fun aProgramWithOnePhaseHasNoPhaseLayerAndAddingAPhaseShowsIt() {
        data.insert(programRow("strength", "My split"))
        data.insertPhase("strength", "only", 0, null, days = 4)

        editing { viewModel, single ->
            assertThat(single.timeline).isEmpty()
            assertThat(single.headers()).isEmpty()
            assertThat(single.items.filterIsInstance<ProgramItem.Day>().map(ProgramItem.Day::number))
                .containsExactly(1, 2, 3, 4)
            assertThat(single.singlePhaseId).isEqualTo("only")

            viewModel.phases.onAdd()

            val layered = await { state -> state.headers().size == 2 }
            assertThat(layered.timeline.size).isEqualTo(2)
            assertThat(layered.singlePhaseId).isNull()
            assertThat(layered.undo).isNull()
            assertThat(
                layered.items
                    .take(9)
                    .filterIsInstance<ProgramItem.Day>()
                    .size,
            ).isEqualTo(4)
            assertThat(stored().map { phase -> phase.days.size }).containsExactly(4, 1)
            assertThat(stored().last().length).isEqualTo(PhaseLength.Once)
            assertThat(
                stored()
                    .last()
                    .days
                    .single()
                    .sessions.size,
            ).isEqualTo(1)
        }
    }

    @Test
    fun addingAPhaseAfterAForeverOneMakesItRunOnceAndUndoTakesBothBack() {
        data.insertStrength()

        editing { viewModel, _ ->
            viewModel.phases.onAdd()

            val state = await { state -> state.headers().size == 4 }
            val undo = checkNotNull(state.undo)
            assertThat(undo.message).isEqualTo(R.string.program_phase_forever_ended)
            assertThat(undo.name).isEqualTo("Peak")
            assertThat(state.headers()[2].length).isEqualTo(PhaseLength.Once)
            assertThat(stored()[2].length).isEqualTo(PhaseLength.Once)

            viewModel.callbacks.onUndo(undo.id)

            await { restored -> restored.headers().size == 3 && restored.undo == null }
            assertThat(stored().map { phase -> phase.length })
                .containsExactly(PhaseLength.Repeat(4), PhaseLength.Repeat(3), PhaseLength.Forever)
        }
    }

    @Test
    fun movingAForeverPhaseForwardMakesItRunOnceAndUndoRestoresBoth() {
        data.insertStrength()

        editing { viewModel, _ ->
            viewModel.phases.onMoveUp("peak")

            val state = await { state -> state.names() == listOf("Base", "Peak", "Build") }
            val undo = checkNotNull(state.undo)
            assertThat(undo.message).isEqualTo(R.string.program_item_moved)
            assertThat(undo.position).isEqualTo(2)
            assertThat(stored()[1].length).isEqualTo(PhaseLength.Once)

            viewModel.callbacks.onUndo(undo.id)

            await { restored -> restored.names() == listOf("Base", "Build", "Peak") }
            assertThat(stored().map { phase -> phase.name }).containsExactly("Base", "Build", "Peak")
            assertThat(stored().last().length).isEqualTo(PhaseLength.Forever)
        }
    }

    @Test
    fun aDeletedPhaseComesBackInItsPlaceWithUndo() {
        data.insertStrength()
        val before = stored()

        editing { viewModel, _ ->
            viewModel.phases.onDelete("build")

            val state = await { state -> state.headers().size == 2 }
            val undo = checkNotNull(state.undo)
            assertThat(undo.message).isEqualTo(R.string.item_deleted)
            assertThat(undo.name).isEqualTo("Build")
            assertThat(stored().map { phase -> phase.name }).containsExactly("Base", "Peak")

            viewModel.callbacks.onUndo(undo.id)

            await { restored -> restored.names() == listOf("Base", "Build", "Peak") }
            assertThat(stored()).isEqualTo(before)
        }
    }

    @Test
    fun aDuplicateFollowsItsSourceWithTheSameDaysAndUndoRemovesIt() {
        data.insertStrength()

        editing { viewModel, _ ->
            viewModel.phases.onDuplicate("base")

            val state = await { state -> state.headers().size == 4 }
            assertThat(state.names()).containsExactly("Base", "Base (copy)", "Build", "Peak")
            val copy = stored()[1]
            assertThat(copy.days.size).isEqualTo(7)
            assertThat(copy.length).isEqualTo(PhaseLength.Repeat(4))

            viewModel.callbacks.onUndo(checkNotNull(state.undo).id)

            await { restored -> restored.headers().size == 3 }
            assertThat(stored().map { phase -> phase.name }).containsExactly("Base", "Build", "Peak")
        }
    }

    @Test
    fun aNewerChangeReplacesTheUndoOfferAndKeepsTheEarlierChange() {
        data.insertStrength()

        editing { viewModel, _ ->
            viewModel.phases.onDelete("build")
            val first = checkNotNull(await { state -> state.undo != null }.undo)

            viewModel.phases.onLengthChange("base", PhaseLength.Once)
            val second =
                checkNotNull(await { state -> state.undo?.message == R.string.program_phase_length_changed }.undo)

            viewModel.callbacks.onUndo(first.id)
            viewModel.callbacks.onUndo(second.id)

            await { state -> state.headers().first().days == 28 && state.undo == null }
            assertThat(stored().map { phase -> phase.name }).containsExactly("Base", "Peak")
            assertThat(stored().first().length).isEqualTo(PhaseLength.Repeat(4))
        }
    }

    @Test
    fun aDismissedOfferIsGoneAndTheChangeStays() {
        data.insertStrength()

        editing { viewModel, _ ->
            viewModel.phases.onDelete("build")
            val undo = checkNotNull(await { state -> state.undo != null }.undo)

            viewModel.callbacks.onUndoDismiss(undo.id)

            await { state -> state.undo == null }
            assertThat(stored().map { phase -> phase.name }).containsExactly("Base", "Peak")
        }
    }

    @Test
    fun aGapIsStoredWithoutAnUndoOfferAndKeepsTheDays() {
        data.insertStrength()

        editing { viewModel, _ ->
            viewModel.phases.onGapChange("build", 7)

            val state = await { state -> state.headers().getOrNull(1)?.gapDays == 7 }
            assertThat(state.undo).isNull()
            assertThat(stored()[1].gapDays).isEqualTo(7)
            assertThat(stored()[1].days.size).isEqualTo(7)
        }
    }

    @Test
    fun aStepGoesOnFromTheShownValueWhenTheStoredOneIsOutOfRange() {
        data.insert(programRow("strength", "My split"))
        data.insertPhase("strength", "base", 0, "Base", lengthKind = "repeat", repeatCount = 500, gapDays = 500)
        data.insertPhase("strength", "peak", 1, "Peak")

        editing { viewModel, _ ->
            viewModel.phases.onRepeatStep("base", -1)
            viewModel.phases.onGapStep("base", -1)

            val state = await { state -> state.headers().first().gapDays == 89 }
            assertThat(state.undo?.message).isEqualTo(R.string.program_phase_length_changed)
            assertThat(stored().first().length).isEqualTo(PhaseLength.Repeat(98))
            assertThat(stored().first().gapDays).isEqualTo(89)
        }
    }

    @Test
    fun theSettingsOfAPhaseOfferForeverOnlyWhenItIsLast() {
        data.insertStrength()

        editing { viewModel, _ ->
            viewModel.phases.onSettingsOpen("base")
            assertThat(await { state -> state.settings != null }.settings?.foreverAllowed).isNotNull().isFalse()

            viewModel.phases.onSettingsOpen("peak")
            assertThat(await { state -> state.settings?.phaseId == "peak" }.settings?.foreverAllowed)
                .isNotNull()
                .isTrue()
        }
    }

    @Test
    fun theOnlyPhasesLengthIsOfferedBackWithoutNamingAPhase() {
        data.insert(programRow("strength", "My split"))
        data.insertPhase("strength", "only", 0, null)

        editing { viewModel, _ ->
            viewModel.phases.onLengthChange("only", PhaseLength.Repeat(3))

            val state = await { state -> state.undo != null }
            assertThat(state.undo?.message).isEqualTo(R.string.program_length_changed)
        }
    }

    @Test
    fun aTypedPhaseNameShowsAtOnceAndIsStoredWhenTheSettingsClose() {
        data.insertStrength()

        editing { viewModel, _ ->
            viewModel.phases.onSettingsOpen("base")
            viewModel.phases.onNameChange("Hypertrophy")
            await { state -> state.names().firstOrNull() == "Hypertrophy" }

            viewModel.phases.onSettingsClose()

            await { state -> state.settings == null }
            assertThat(stored().first().name).isEqualTo("Hypertrophy")
        }
    }

    @Test
    fun aPhaseNameThatIsTooLongShowsWhyAndIsNotStored() {
        data.insertStrength()

        editing { viewModel, _ ->
            viewModel.phases.onSettingsOpen("base")
            viewModel.phases.onNameChange("a".repeat(41))

            val state = await { state -> state.settings?.nameError != null }
            assertThat(state.settings?.nameError).isEqualTo(NameError.TOO_LONG)
            viewModel.phases.onSettingsClose()
            assertThat(stored().first().name).isEqualTo("Base")
        }
    }

    @Test
    fun aNameChangedElsewhereShowsInTheFieldAlsoAfterTyping() {
        data.insertStrength()

        editing { viewModel, _ ->
            viewModel.changeName("Typed")
            viewModel.flush()
            await { state -> state.title == "Typed" }
            data.awaitWrites()

            val stored = checkNotNull(data.programRow("strength"))
            data.update(stored.copy(name = "Synced", nameChangedAt = NOW.plusSeconds(60)))

            val state = await { state -> state.title == "Synced" && state.name == "Synced" }
            assertThat(state.nameResets).isEqualTo(1)
        }
    }

    @Test
    fun aRejectedChangeShowsTheStoredPlanAgainWithoutAnUndoOffer() {
        data.insertStrength()
        data.database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_phases BEFORE UPDATE ON program_phase BEGIN SELECT RAISE(ABORT, 'full'); END",
        )

        editing { viewModel, _ ->
            viewModel.phases.onDelete("build")

            val state = await { state -> state.message != null && state.headers().size == 3 }
            assertThat(state.message?.message).isEqualTo(R.string.program_save_failed)
            assertThat(state.undo).isNull()
        }
    }
}
