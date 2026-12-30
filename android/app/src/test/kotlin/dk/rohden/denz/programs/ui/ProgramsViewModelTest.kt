package dk.rohden.denz.programs.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.domain.exercise.NameError
import dk.rohden.denz.testing.DEMO_PROGRAM
import dk.rohden.denz.testing.DEMO_PROGRAM_ID
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.demoBundle
import dk.rohden.denz.testing.programRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class ProgramsViewModelTest {
    private val data = MasterDataFixture()
    private val harness = ViewModelHarness(data)
    private var models = 0

    @After
    fun close() {
        harness.close()
        data.close()
    }

    private fun viewModel(savedState: SavedStateHandle = SavedStateHandle()): ProgramsViewModel {
        val viewModel =
            harness.register(
                "programs-${models++}",
                ProgramsViewModel(
                    data.programRepository,
                    data.planWriter,
                    savedState,
                    Dispatchers.Default,
                    data.planSharing,
                    data.clock,
                ),
            )
        viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
        harness.awaitTrue { viewModel.uiState.value.loaded }
        return viewModel
    }

    private fun ProgramsViewModel.typeName(name: String) {
        startNewProgram()
        chooseBlank()
        changeName(name)
        harness.awaitTrue { uiState.value.newProgram?.name == name }
    }

    @Test
    fun programsAreGroupedByLifecycleAndSortedByName() {
        data.insert(programRow("r", "Running"))
        data.insert(programRow("b", "Base 2025", "completed"))
        data.insert(programRow("s", "Strength", "active"))
        data.insert(programRow("a", "Arms", "of_a_newer_version"))

        val sections = viewModel().uiState.value.sections

        assertThat(sections.map { it.group })
            .containsExactly(ProgramGroup.ACTIVE, ProgramGroup.DRAFTS, ProgramGroup.COMPLETED)
        assertThat(sections.map { section -> section.rows.map { it.name } })
            .containsExactly(listOf("Strength"), listOf("Arms", "Running"), listOf("Base 2025"))
    }

    @Test
    fun todayForStartDateUsesTheInjectedClockInTheRegionalZone() {
        val viewModel =
            harness.register(
                "regional-today",
                ProgramsViewModel(
                    data.programRepository,
                    data.planWriter,
                    SavedStateHandle(),
                    Dispatchers.Default,
                    data.planSharing,
                    Clock.fixed(Instant.parse("2026-12-21T00:30:00Z"), ZoneOffset.UTC),
                ),
            )

        assertThat(viewModel.todayIn(ZoneId.of("America/Los_Angeles"))).isEqualTo(LocalDate.of(2026, 12, 20))
        assertThat(viewModel.todayIn(ZoneId.of("Europe/Copenhagen"))).isEqualTo(LocalDate.of(2026, 12, 21))
    }

    @Test
    fun aConfirmedNameStoresADraftAndOpensItOnce() {
        val viewModel = viewModel()
        viewModel.typeName("My split")

        viewModel.createProgram()
        harness.awaitTrue { viewModel.uiState.value.openProgramId != null }

        val stored = data.storedPrograms().single()
        assertThat(stored.name).isEqualTo("My split")
        assertThat(stored.lifecycle).isEqualTo("draft")
        assertThat(viewModel.uiState.value.openProgramId).isEqualTo(stored.id)
        assertThat(viewModel.uiState.value.newProgram).isNull()

        viewModel.programOpened()
        harness.awaitTrue { viewModel.uiState.value.openProgramId == null }
    }

    @Test
    fun leavingWithoutANameStoresNothing() {
        val viewModel = viewModel()
        viewModel.startNewProgram()
        viewModel.chooseBlank()

        viewModel.dismissNewProgram()
        harness.settle()

        assertThat(data.storedPrograms()).isEmpty()
        harness.awaitTrue { viewModel.uiState.value.newProgram == null }
    }

    @Test
    fun aNameThatCannotBeStoredShowsWhy() {
        val viewModel = viewModel()

        listOf(
            "Push\nPull" to NameError.INVALID_CHARACTERS,
            "   " to NameError.EMPTY,
        ).forEach { (typed, error) ->
            viewModel.typeName(typed)
            viewModel.createProgram()
            harness.settle()

            harness.awaitTrue {
                viewModel.uiState.value.newProgram
                    ?.nameError == error
            }
            assertThat(data.storedPrograms(), typed).isEmpty()
        }
    }

    @Test
    fun aRejectedWriteKeepsTheSheetAndSaysSo() {
        data.database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_programs BEFORE INSERT ON program BEGIN SELECT RAISE(ABORT, 'full'); END",
        )
        val viewModel = viewModel()
        viewModel.typeName("My split")

        viewModel.createProgram()
        harness.awaitTrue {
            viewModel.uiState.value.newProgram
                ?.failed == true
        }

        assertThat(data.storedPrograms()).isEmpty()
        assertThat(viewModel.uiState.value.openProgramId).isNull()
    }

    @Test
    fun theSheetAndItsNameSurviveProcessDeath() {
        val saved = SavedStateHandle()
        viewModel(saved).typeName("Half typed")

        val restored = viewModel(SavedStateHandle(saved.keys().associateWith { saved.get<Any>(it) }))

        harness.awaitTrue { restored.uiState.value.newProgram != null }
        val sheet = checkNotNull(restored.uiState.value.newProgram)
        assertThat(sheet.step == NewProgramStep.NAME).isTrue()
        assertThat(sheet.name).isEqualTo("Half typed")
    }

    @Test
    fun theCatalogueIsOfferedOnlyWhileDefaultProgramsAreShown() {
        data.seed(demoBundle())
        data.insert(programRow("r", "Running"))
        val viewModel = viewModel()

        harness.awaitTrue {
            viewModel.uiState.value.catalogue
                .isNotEmpty()
        }
        val row =
            viewModel.uiState.value.catalogue
                .single()
        assertThat(listOf(row.id, row.name, row.phases, row.days))
            .containsExactly(DEMO_PROGRAM_ID, DEMO_PROGRAM, 2, 3)
        // The catalogue's programs are not among the user's.
        assertThat(
            viewModel.uiState.value.sections
                .flatMap { it.rows }
                .map { it.name },
        ).containsExactly("Running")

        data.defaultContent.setShowDefaultPrograms(false)
        harness.awaitTrue {
            viewModel.uiState.value.catalogue
                .isEmpty()
        }
    }

    @Test
    fun twoQuickStartsOfADefaultProgramMakeOneActiveCopy() {
        data.seed(demoBundle())
        val viewModel = viewModel()

        viewModel.actions.start(DEMO_PROGRAM_ID)
        viewModel.actions.start(DEMO_PROGRAM_ID)
        viewModel.actions.confirmStart(LocalDate.of(2026, 12, 21))
        harness.settle()

        assertThat(data.storedPrograms().single().lifecycle).isEqualTo("active")
        assertThat(
            runBlocking {
                data.database
                    .programRunDao()
                    .findLiveForProgram(data.storedPrograms().single().id)
                    .single()
                    .startDay
            },
        ).isEqualTo(LocalDate.of(2026, 12, 21).toEpochDay())
        assertThat(viewModel.uiState.value.openProgramId).isNull()
    }

    @Test
    fun cancellingAStartOfADefaultProgramLeavesNoCopy() {
        data.seed(demoBundle())
        val viewModel = viewModel()

        viewModel.actions.start(DEMO_PROGRAM_ID)
        harness.awaitTrue { viewModel.uiState.value.startDateRequest != null }
        viewModel.actions.cancelStart()
        harness.settle()

        assertThat(viewModel.uiState.value.startDateRequest).isNull()
        assertThat(data.storedPrograms()).isEmpty()
    }

    @Test
    fun aRejectedStartOfADefaultProgramStoresNoPartOfACopy() {
        data.seed(demoBundle())
        data.database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_sets BEFORE INSERT ON program_set BEGIN SELECT RAISE(ABORT, 'full'); END",
        )

        val copied = runBlocking { data.planWriter.copy(DEMO_PROGRAM_ID, start = true).await() }

        assertThat(copied).isNull()
        assertThat(data.storedPrograms()).isEmpty()
    }

    @Test
    fun startBlankAsksForTheNameAtOnce() {
        val viewModel = viewModel()

        viewModel.startBlank()

        harness.awaitTrue {
            viewModel.uiState.value.newProgram
                ?.step == NewProgramStep.NAME
        }
    }
}
