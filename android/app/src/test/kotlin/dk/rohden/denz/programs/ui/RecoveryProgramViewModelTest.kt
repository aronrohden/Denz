package dk.rohden.denz.programs.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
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

@RunWith(RobolectricTestRunner::class)
@OptIn(ExperimentalCoroutinesApi::class)
class RecoveryProgramViewModelTest {
    private val data = MasterDataFixture()
    private val harness = ViewModelHarness(data)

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
    fun pillsFollowRecoveryModeChangesInLiveEditorState() =
        runBlocking {
            val viewModel = viewModel()
            val sessionState = viewModel.session("push")
            sessionState.onEach { }.launchIn(viewModel.viewModelScope)

            viewModel.uiState.test {
                awaitItem()
                harness.awaitTrue {
                    viewModel.uiState.value.loaded &&
                        viewModel.uiState.value.recoveryCount == 1 &&
                        sessionState.value.onlyBlockPill() != null
                }
                var warned = awaitItem()
                while (warned.recoveryCount != 1 || !warned.loaded) warned = awaitItem()

                assertThat(warned.sessionPill("push").withoutDetails()).isEqualTo(RecoveryPillModel("Chest", 24, 48, 0))
                assertThat(sessionState.value.onlyBlockPill().withoutDetails())
                    .isEqualTo(RecoveryPillModel("Chest", 24, 48, 0))

                data.preferences.setRecoveryMode(RecoveryMode.OFF)
                data.awaitWrites()
                harness.awaitTrue {
                    viewModel.uiState.value.recoveryCount == 0 &&
                        sessionState.value.onlyBlockPill() == null
                }
                var off = awaitItem()
                while (off.recoveryCount != 0) off = awaitItem()
                assertThat(off.sessionPill("push")).isNull()
                assertThat(sessionState.value.onlyBlockPill()).isNull()

                data.preferences.setRecoveryMode(RecoveryMode.WARN)
                data.awaitWrites()
                harness.awaitTrue { viewModel.uiState.value.recoveryCount == 1 }
                var onAgain = awaitItem()
                while (onAgain.recoveryCount != 1) onAgain = awaitItem()
                assertThat(onAgain.sessionPill("push").withoutDetails())
                    .isEqualTo(RecoveryPillModel("Chest", 24, 48, 0))
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun pillsFollowPlanEditsInLiveEditorState() =
        runBlocking {
            val viewModel = viewModel()
            val sessionState = viewModel.session("push")
            sessionState.onEach { }.launchIn(viewModel.viewModelScope)

            viewModel.uiState.test {
                awaitItem()
                harness.awaitTrue {
                    viewModel.uiState.value.loaded &&
                        viewModel.uiState.value.recoveryCount == 1 &&
                        sessionState.value.onlyBlockPill() != null
                }
                var warned = awaitItem()
                while (warned.recoveryCount != 1 || !warned.loaded) warned = awaitItem()
                assertThat(warned.sessionPill("push").withoutDetails())
                    .isEqualTo(RecoveryPillModel("Chest", 24, 48, 0))

                viewModel.callbacks.blocks.onRemove("push-block")
                harness.awaitTrue {
                    viewModel.uiState.value.recoveryCount == 0 && sessionState.value.blocks.isEmpty()
                }
                var edited = awaitItem()
                while (edited.recoveryCount != 0) edited = awaitItem()
                assertThat(edited.sessionPill("push")).isNull()
                assertThat(sessionState.value.blocks).isEmpty()
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun changingRecoveryPeriodUpdatesProgramAndBlockPillsLive() =
        runBlocking {
            val viewModel = viewModel()
            viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
            val sessionState = viewModel.session("push")
            sessionState.onEach { }.launchIn(viewModel.viewModelScope)
            harness.awaitTrue {
                viewModel.uiState.value.loaded &&
                    viewModel.uiState.value.recoveryCount == 1 &&
                    sessionState.value.onlyBlockPill() != null
            }

            data.update(checkNotNull(data.storedNamed("Chest")).copy(recoverySeconds = 24.0 * 60 * 60))
            data.awaitWrites()

            harness.awaitTrue {
                viewModel.uiState.value.recoveryCount == 0 &&
                    viewModel.uiState.value.sessionPill("push") == null &&
                    sessionState.value.onlyBlockPill() == null
            }
            assertThat(checkNotNull(data.storedNamed("Chest")).recoverySeconds).isEqualTo(24.0 * 60 * 60)
        }

    @Test
    fun increasingRecoveryPeriodAddsProgramAndBlockPillsLive() =
        runBlocking {
            val viewModel = viewModel()
            viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
            val sessionState = viewModel.session("push")
            sessionState.onEach { }.launchIn(viewModel.viewModelScope)
            harness.awaitTrue {
                viewModel.uiState.value.loaded &&
                    viewModel.uiState.value.recoveryCount == 1 &&
                    sessionState.value.onlyBlockPill() != null
            }

            viewModel.callbacks.days.onReorder("day-2", listOf("day-1", "day-3", "day-2"))
            data.awaitWrites()
            val storedAfterMove = checkNotNull(data.programRepository.observeTree("p").first())
            assertThat(
                storedAfterMove.phases
                    .single()
                    .days
                    .map { it.id },
            ).isEqualTo(listOf("day-1", "day-3", "day-2"))
            harness.awaitTrue {
                viewModel.uiState.value.recoveryCount == 0 &&
                    viewModel.uiState.value.sessionPill("push") == null &&
                    sessionState.value.onlyBlockPill() == null
            }

            data.update(checkNotNull(data.storedNamed("Chest")).copy(recoverySeconds = 72.0 * 60 * 60))
            data.awaitWrites()

            harness.awaitTrue {
                viewModel.uiState.value.recoveryCount == 1 &&
                    viewModel.uiState.value.sessionPill("push") != null &&
                    sessionState.value.onlyBlockPill() != null
            }
            assertThat(
                viewModel.uiState.value
                    .sessionPill("push")
                    ?.withoutDetails(),
            ).isEqualTo(RecoveryPillModel("Chest", 48, 72, 0))
            assertThat(sessionState.value.onlyBlockPill()?.withoutDetails())
                .isEqualTo(RecoveryPillModel("Chest", 48, 72, 0))
            assertThat(checkNotNull(data.storedNamed("Chest")).recoverySeconds).isEqualTo(72.0 * 60 * 60)
        }

    @Test
    fun moveDayMarksCandidatePositionsAndUsesTheNormalReorderUndoPath() =
        runBlocking {
            val viewModel = viewModel()
            viewModel.uiState.test {
                awaitItem()
                harness.awaitTrue { viewModel.uiState.value.loaded && viewModel.uiState.value.recoveryCount == 1 }
                var state = viewModel.uiState.value
                while (state.recoveryWarnings.isEmpty()) state = awaitItem()
                val pill = state.sessionPill("push") ?: error("Expected the Push recovery pill")

                viewModel.callbacks.recovery.onMoveDay(pill)
                harness.awaitTrue {
                    viewModel.uiState.value.moveDay
                        ?.positions
                        ?.all { it.clearsConflict != null } == true
                }
                val sheet = checkNotNull(viewModel.uiState.value.moveDay)
                assertThat(sheet.dayId).isEqualTo("day-2")
                assertThat(sheet.positions.map { it.clearsConflict }).isEqualTo(listOf(true, false, true))
                val clearingPosition = sheet.positions.last()
                assertThat(clearingPosition.orderedDayIds).isEqualTo(listOf("day-1", "day-3", "day-2"))

                viewModel.callbacks.recovery.onMoveDayDismiss()
                viewModel.callbacks.days.onReorder(sheet.dayId, clearingPosition.orderedDayIds)
                data.awaitWrites()
                val storedAfterMove = checkNotNull(data.programRepository.observeTree("p").first())
                assertThat(
                    storedAfterMove.phases
                        .single()
                        .days
                        .map { it.id },
                ).isEqualTo(listOf("day-1", "day-3", "day-2"))
                harness.awaitTrue { viewModel.uiState.value.recoveryCount == 0 }
                assertThat(viewModel.uiState.value.recoveryCount).isEqualTo(0)
                val undo = checkNotNull(viewModel.uiState.value.undo)

                viewModel.callbacks.onUndo(undo.id)
                data.awaitWrites()
                val storedAfterUndo = checkNotNull(data.programRepository.observeTree("p").first())
                assertThat(
                    storedAfterUndo.phases
                        .single()
                        .days
                        .map { it.id },
                ).isEqualTo(listOf("day-1", "day-2", "day-3"))
                harness.awaitTrue { viewModel.uiState.value.recoveryCount == 1 }
                assertThat(
                    viewModel.uiState.value
                        .sessionPill("push")
                        ?.muscleName,
                ).isEqualTo("Chest")
                cancelAndIgnoreRemainingEvents()
            }
        }

    private fun ProgramUiState.sessionPill(sessionId: String): RecoveryPillModel? =
        items
            .filterIsInstance<ProgramItem.Day>()
            .flatMap { it.sessions }
            .single { it.id == sessionId }
            .recoveryPill

    private fun SessionUiState.onlyBlockPill(): RecoveryPillModel? = blocks.singleOrNull()?.recoveryPill

    private fun RecoveryPillModel?.withoutDetails(): RecoveryPillModel? = this?.copy(conflicts = emptyList())

    private fun viewModel(): ProgramEditorViewModel =
        harness.register(
            "recovery-program",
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
            ),
        )
}
