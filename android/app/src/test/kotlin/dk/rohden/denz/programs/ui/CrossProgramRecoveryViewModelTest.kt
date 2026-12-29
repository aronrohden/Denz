package dk.rohden.denz.programs.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.data.recovery.ProjectedSession
import dk.rohden.denz.data.recovery.ProjectedSessionsSource
import dk.rohden.denz.domain.program.Lifecycle
import dk.rohden.denz.domain.program.PlanEdit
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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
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
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Optional

@RunWith(RobolectricTestRunner::class)
@OptIn(ExperimentalCoroutinesApi::class)
class CrossProgramRecoveryViewModelTest {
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
    fun activeProgramsShowTheOtherProgramAndCalendarMomentForTheWorstCrossConflict() =
        runBlocking {
            val source = prepareCrossPrograms()
            val viewModel = viewModel(source)
            viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)

            harness.awaitTrue {
                viewModel.uiState.value.loaded && viewModel.uiState.value
                    .sessionPill("push")
                    ?.elapsedHours == 11
            }

            val pill = checkNotNull(viewModel.uiState.value.sessionPill("push"))
            assertThat(pill.copy(conflicts = emptyList())).isEqualTo(RecoveryPillModel("Quads", 11, 48, 0))
            val cross = pill.conflicts.single { it.crossProgram }
            assertThat(cross.otherProgramName).isEqualTo("Run plan")
            assertThat(cross.otherSessionName).isEqualTo("Intervals")
            assertThat(cross.otherDate).isEqualTo(LocalDate.of(2026, 12, 22))
            assertThat(cross.otherTime).isEqualTo(LocalTime.of(7, 0))
            assertThat(source.queries.single().days).isEqualTo(28)
            assertThat(source.queries.single().from).isEqualTo(LocalDate.of(2026, 12, 20))
        }

    @Test
    fun draftProgramsDoNotTakePartInCalendarConflicts() =
        runBlocking {
            val source = prepareCrossPrograms(runLifecycle = Lifecycle.Known.DRAFT.code)
            val viewModel = viewModel(source)
            viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)

            harness.awaitTrue { viewModel.uiState.value.loaded && viewModel.uiState.value.recoveryCount == 1 }

            val pill = checkNotNull(viewModel.uiState.value.sessionPill("push"))
            assertThat(pill.elapsedHours).isEqualTo(24)
            assertThat(pill.conflicts.filter { it.crossProgram }).isEmpty()
        }

    @Test
    fun disablingTheSettingLeavesOnlyWithinProgramFindingsAndDoesNotQueryTheProjection() =
        runBlocking {
            val source = prepareCrossPrograms(crossProgramRecovery = false)
            val viewModel = viewModel(source)
            viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)

            harness.awaitTrue { viewModel.uiState.value.loaded && viewModel.uiState.value.recoveryCount == 1 }

            val pill = checkNotNull(viewModel.uiState.value.sessionPill("push"))
            assertThat(pill.elapsedHours).isEqualTo(24)
            assertThat(pill.conflicts.filter { it.crossProgram }).isEmpty()
            assertThat(source.queries).isEmpty()
        }

    @Test
    fun withoutAProjectedSessionsBindingOnlyWithinProgramConflictsAppear() =
        runBlocking {
            prepareCrossPrograms()
            val viewModel = viewModel()
            viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)

            harness.awaitTrue { viewModel.uiState.value.loaded && viewModel.uiState.value.recoveryCount == 1 }

            val pill = checkNotNull(viewModel.uiState.value.sessionPill("push"))
            assertThat(pill.elapsedHours).isEqualTo(24)
            assertThat(pill.conflicts.filter { it.crossProgram }).isEmpty()
        }

    @Test
    fun aCrossProgramConflictInRefuseModeDoesNotBlockTheSavedStrengthEdit() =
        runBlocking {
            val source = prepareCrossPrograms(mode = RecoveryMode.REFUSE, clearStrength = true, addSquat = true)
            val viewModel = viewModel(source)
            viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
            harness.awaitTrue { viewModel.uiState.value.loaded && viewModel.uiState.value.recoveryCount == 0 }

            viewModel.callbacks.blocks.onAdd("push", "squat", "squat-option")

            harness.awaitTrue {
                viewModel.uiState.value
                    .sessionPill("push")
                    ?.elapsedHours == 11
            }
            data.awaitWrites()
            val storedStrength = checkNotNull(data.programRepository.observeTree("p").first())
            assertThat(
                storedStrength
                    .session("push")
                    ?.blocks
                    ?.single()
                    ?.exerciseId,
            ).isEqualTo("squat")
            assertThat(
                viewModel.uiState.value
                    .sessionPill("push")
                    ?.conflicts
                    ?.single()
                    ?.crossProgram,
            ).isEqualTo(true)
            assertThat(viewModel.uiState.value.refusal).isNull()
        }

    @Test
    fun movingADayCanClearItsWithinConflictWhileKeepingTheCrossProgramConflict() =
        runBlocking {
            val source = prepareCrossPrograms(mode = RecoveryMode.REFUSE)
            val viewModel = viewModel(source)
            viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
            harness.awaitTrue {
                val conflicts =
                    viewModel.uiState.value
                        .sessionPill("push")
                        ?.conflicts
                        .orEmpty()
                viewModel.uiState.value.loaded && conflicts.any { !it.crossProgram } &&
                    conflicts.any { it.crossProgram }
            }
            val pill = checkNotNull(viewModel.uiState.value.sessionPill("push"))

            viewModel.callbacks.recovery.onMoveDay(pill)
            harness.awaitTrue {
                viewModel.uiState.value.moveDay
                    ?.positions
                    ?.all { it.clearsConflict != null } == true
            }
            val sheet = checkNotNull(viewModel.uiState.value.moveDay)
            val clearsWithinConflict = sheet.positions.last()
            assertThat(clearsWithinConflict.clearsConflict).isEqualTo(true)
            assertThat(clearsWithinConflict.unavailable).isEqualTo(false)

            viewModel.callbacks.recovery.onMoveDayDismiss()
            viewModel.callbacks.days.onReorder(sheet.dayId, clearsWithinConflict.orderedDayIds)
            harness.awaitTrue {
                viewModel.uiState.value.sessionPill("push")?.conflicts?.let { conflicts ->
                    conflicts.size == 1 && conflicts.single().crossProgram
                } == true
            }
            data.awaitWrites()
            val stored = checkNotNull(data.programRepository.observeTree("p").first())
            assertThat(
                stored.phases
                    .single()
                    .days
                    .map { it.id },
            ).isEqualTo(listOf("day-1", "day-3", "day-2"))
            assertThat(
                viewModel.uiState.value
                    .sessionPill("push")
                    ?.elapsedHours,
            ).isEqualTo(11)
        }

    private fun ProgramUiState.sessionPill(sessionId: String): RecoveryPillModel? =
        items
            .filterIsInstance<ProgramItem.Day>()
            .flatMap { it.sessions }
            .singleOrNull { it.id == sessionId }
            ?.recoveryPill

    private fun viewModel(source: ProjectedSessionsSource? = null): ProgramEditorViewModel =
        harness.register(
            "cross-program-recovery-${models++}",
            ProgramEditorViewModel(
                data.programRepository,
                data.planWriter,
                data.recoveryInputsReader,
                SavedStateHandle(mapOf("programId" to "p")),
                UnconfinedTestDispatcher(),
                data.ids,
                data.gymSupport,
                data.planSharing,
                testWording(),
                data.localUserEdits,
                Optional.ofNullable(source),
                crossProgramClock(),
                data.scope,
            ),
        )

    private suspend fun prepareCrossPrograms(
        runLifecycle: String = Lifecycle.Known.ACTIVE.code,
        crossProgramRecovery: Boolean = true,
        mode: RecoveryMode = RecoveryMode.WARN,
        clearStrength: Boolean = false,
        addSquat: Boolean = false,
    ): FakeProjectedSessionsSource {
        data.update(checkNotNull(data.storedNamed("Quads")).copy(recoverySeconds = 48.0 * 60 * 60))
        data.update(
            checkNotNull(data.exerciseRow("press")).copy(primaryMuscleId = MasterDataFixture.defaultId("quads")),
        )
        if (addSquat) {
            data.addChestExercise("squat", "Squat")
            data.update(
                checkNotNull(data.exerciseRow("squat")).copy(primaryMuscleId = MasterDataFixture.defaultId("quads")),
            )
        }
        data.update(checkNotNull(data.programRow("p")).copy(lifecycle = Lifecycle.Known.ACTIVE.code))
        data.insert(programRow("run", "Run plan", runLifecycle))
        data.insertPhases(phaseRow("run-phase", "run"))
        data.insertDays(dayRow("run-day", "run", "run-phase"))
        data.insertSessions(sessionRow("intervals", "run", "run-day", name = "Intervals"))
        data.insertBlocks(blockRow("intervals-block", "run", "intervals", "press"))
        if (clearStrength) {
            assertThat(data.planWriter.write("p", PlanEdit.DeleteBlock("upper-block")).await()).isEqualTo(true)
            assertThat(data.planWriter.write("p", PlanEdit.DeleteBlock("push-block")).await()).isEqualTo(true)
        }
        data.preferences.setCrossProgramRecovery(crossProgramRecovery)
        data.preferences.setRecoveryMode(mode)
        data.awaitWrites()
        return FakeProjectedSessionsSource { from, _ ->
            val tuesday = from.plusDays(2)
            listOf(
                ProjectedSession("run", "Run plan", "intervals", tuesday, 7 * 60),
                ProjectedSession("p", "Strength", "push", tuesday, 18 * 60),
            )
        }
    }

    private fun crossProgramClock(): Clock = Clock.fixed(MasterDataFixture.NOW, ZoneId.of("Europe/Copenhagen"))

    private class FakeProjectedSessionsSource(
        private val projections: (LocalDate, Int) -> List<ProjectedSession>,
    ) : ProjectedSessionsSource {
        val queries = mutableListOf<ProjectionQuery>()

        override fun observeUpcoming(
            from: LocalDate,
            days: Int,
        ): Flow<List<ProjectedSession>> {
            queries += ProjectionQuery(from, days)
            return flowOf(projections(from, days))
        }
    }

    private data class ProjectionQuery(
        val from: LocalDate,
        val days: Int,
    )
}
