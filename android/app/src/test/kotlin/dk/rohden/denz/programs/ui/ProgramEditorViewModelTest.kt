package dk.rohden.denz.programs.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.R
import dk.rohden.denz.data.schedule.ScheduleDay
import dk.rohden.denz.data.schedule.ScheduleSnapshot
import dk.rohden.denz.data.schedule.ScheduleSource
import dk.rohden.denz.domain.exercise.NameError
import dk.rohden.denz.domain.schedule.Decision
import dk.rohden.denz.domain.schedule.ProgramRun
import dk.rohden.denz.domain.schedule.ScheduleProjector
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.insertStrength
import dk.rohden.denz.testing.testWording
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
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
import java.time.ZoneOffset
import java.util.Optional

@RunWith(RobolectricTestRunner::class)
class ProgramEditorViewModelTest {
    private val data = MasterDataFixture()
    private val harness = ViewModelHarness(data)
    private var models = 0

    @After
    fun close() {
        harness.close()
        data.close()
    }

    private val id by lazy { checkNotNull(runBlocking { data.planWriter.createBlank("Split").await() }) }

    private fun handle() = SavedStateHandle(mapOf("programId" to id))

    private fun viewModel(
        savedState: SavedStateHandle = handle(),
        scheduleSource: Optional<ScheduleSource> = Optional.empty(),
    ): ProgramEditorViewModel {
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
                    scheduleSource = scheduleSource,
                ),
            )
        viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
        harness.awaitTrue { viewModel.uiState.value.loaded }
        return viewModel
    }

    private fun storedName(): String {
        data.awaitWrites()
        return checkNotNull(data.programRow(id)).name
    }

    @Test
    fun aNewProgramListsItsDayAndEmptySessionDirectly() {
        val uiState = viewModel().uiState.value

        assertThat(uiState.title).isEqualTo("Split")
        assertThat(uiState.items.map { it::class })
            .containsExactly(ProgramItem.Day::class, ProgramItem.AddDay::class)
        assertThat((uiState.items.first() as ProgramItem.Day).sessions.single().exercises).isEqualTo(0)
    }

    @Test
    fun anActiveProgramOpensAndMarksThePhaseSelectedByItsProjection() {
        runBlocking {
            data.insertStrength()
            data.planWriter.backfillRuns().await()
        }
        val today = LocalDate.now(data.clock)
        val runRow =
            runBlocking {
                data.database
                    .programRunDao()
                    .findLiveForProgram("strength")
                    .single()
            }
        val run = ProgramRun(runRow.id, runRow.programId, runRow.createdAt, LocalDate.ofEpochDay(runRow.startDay))
        val skeleton = checkNotNull(runBlocking { data.programRepository.observeSkeleton("strength").first() })
        val decisions =
            listOf(
                Decision.SkipPhase("skip-base", Instant.EPOCH, "base", today),
                Decision.SkipPhase("skip-build", Instant.EPOCH, "build", today),
            )
        val projection =
            ScheduleProjector.project(
                skeleton,
                run,
                today,
                today.plusDays(40),
                ZoneOffset.UTC,
                decisions,
            )
        val source =
            object : ScheduleSource {
                override fun observeProjections(horizonDays: Long) =
                    flowOf(ScheduleSnapshot(ScheduleDay(today, ZoneOffset.UTC), listOf(projection)))
            }
        val viewModel =
            viewModel(
                savedState = SavedStateHandle(mapOf("programId" to "strength")),
                scheduleSource = Optional.of(source),
            )

        harness.awaitTrue { viewModel.uiState.value.schedule.currentPhaseId == "peak" }
        val state = viewModel.uiState.value

        assertThat(state.timeline.single { it.id == "peak" }.current).isEqualTo(true)
        assertThat((state.items.filterIsInstance<ProgramItem.PhaseHeader>().single { it.key == "peak" }).open)
            .isEqualTo(true)
    }

    @Test
    fun aTypedNameShowsAtOnceAndIsStoredWithoutSaving() {
        val viewModel = viewModel()

        viewModel.changeName("Renamed")
        harness.awaitTrue { viewModel.uiState.value.title == "Renamed" }
        assertThat(storedName()).isEqualTo("Split")

        harness.settle()

        assertThat(storedName()).isEqualTo("Renamed")
    }

    @Test
    fun leavingBeforeThePauseStoresTheName() {
        viewModel().changeName("Renamed")

        harness.store.clear()

        assertThat(storedName()).isEqualTo("Renamed")
    }

    @Test
    fun leavingTheScreenStoresTheName() {
        val viewModel = viewModel()
        viewModel.changeName("Renamed")

        viewModel.flush()

        assertThat(storedName()).isEqualTo("Renamed")
    }

    @Test
    fun aNameThatWasNotStoredWhenTheProcessDiedIsStored() {
        val saved = handle()
        viewModel(saved).changeName("Renamed")
        assertThat(storedName()).isEqualTo("Split")

        val restored = viewModel(SavedStateHandle(saved.keys().associateWith { saved.get<Any>(it) }))

        assertThat(storedName()).isEqualTo("Renamed")
        harness.awaitTrue { restored.uiState.value.name == "Renamed" }
    }

    @Test
    fun aNameWithALineBreakOrOnlySpacesShowsWhyAndIsNotStored() {
        val viewModel = viewModel()

        listOf(
            "Push\nPull" to NameError.INVALID_CHARACTERS,
            "   " to NameError.EMPTY,
        ).forEach { (typed, error) ->
            viewModel.changeName(typed)
            harness.settle()
            viewModel.flush()

            harness.awaitTrue { viewModel.uiState.value.nameError == error }
            assertThat(viewModel.uiState.value.name).isEqualTo(typed)
            assertThat(viewModel.uiState.value.title).isEqualTo("Split")
            assertThat(storedName()).isEqualTo("Split")
        }
    }

    @Test
    fun aRejectedWriteShowsTheStoredNameAgainAndSaysSo() {
        val viewModel = viewModel()
        data.database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_programs BEFORE UPDATE ON program BEGIN SELECT RAISE(ABORT, 'full'); END",
        )

        viewModel.changeName("Renamed")
        harness.settle()
        harness.awaitTrue { viewModel.uiState.value.message != null }

        harness.awaitTrue { viewModel.uiState.value.name == "Split" }
        assertThat(viewModel.uiState.value.title).isEqualTo("Split")
        val message = checkNotNull(viewModel.uiState.value.message)
        assertThat(message.message).isEqualTo(R.string.program_save_failed)
        assertThat(storedName()).isEqualTo("Split")

        viewModel.dismissMessage(message.id)
        harness.awaitTrue { viewModel.uiState.value.message == null }
    }

    @Test
    fun aProgramThatIsGoneIsReportedAsMissing() {
        val viewModel = viewModel(SavedStateHandle(mapOf("programId" to "gone")))

        harness.awaitTrue { viewModel.uiState.value.missing }
        assertThat(data.programRow("gone")).isNull()
    }
}
