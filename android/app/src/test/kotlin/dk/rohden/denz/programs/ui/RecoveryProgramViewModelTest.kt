package dk.rohden.denz.programs.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.data.program.PlanEditing
import dk.rohden.denz.domain.portable.formatReaders
import dk.rohden.denz.domain.program.Lifecycle
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.block
import dk.rohden.denz.domain.program.dayOfSession
import dk.rohden.denz.domain.program.session
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.portable.data.ImportResult
import dk.rohden.denz.recovery.ui.RecoveryPillModel
import dk.rohden.denz.testing.FakeNetworkMonitor
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.accepted
import dk.rohden.denz.testing.blockRow
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.portableResource
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import dk.rohden.denz.testing.setRow
import dk.rohden.denz.testing.testWording
import kotlinx.coroutines.Deferred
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
import java.time.Clock

@RunWith(RobolectricTestRunner::class)
@OptIn(ExperimentalCoroutinesApi::class)
class RecoveryProgramViewModelTest {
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
            data.update(checkNotNull(data.storedNamed("Chest")).copy(recoverySeconds = 24.0 * 60 * 60))
            data.preferences.setRecoveryMode(RecoveryMode.WARN)
            data.awaitWrites()
            val viewModel = viewModel()
            viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
            val sessionState = viewModel.session("push")
            sessionState.onEach { }.launchIn(viewModel.viewModelScope)
            harness.awaitTrue {
                viewModel.uiState.value.loaded &&
                    viewModel.uiState.value.recoveryCount == 0 &&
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
            ).isEqualTo(RecoveryPillModel("Chest", 24, 72, 0))
            assertThat(sessionState.value.onlyBlockPill()?.withoutDetails())
                .isEqualTo(RecoveryPillModel("Chest", 24, 72, 0))
            assertThat(checkNotNull(data.storedNamed("Chest")).recoverySeconds).isEqualTo(72.0 * 60 * 60)
        }

    @Test
    fun moveDayBeforeTheOtherSessionStillConflictsInWarnMode() =
        runBlocking {
            val viewModel = viewModel()
            viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
            harness.awaitTrue { viewModel.uiState.value.loaded && viewModel.uiState.value.recoveryCount == 1 }

            viewModel.callbacks.recovery.onMoveDay(checkNotNull(viewModel.uiState.value.sessionPill("push")))
            harness.awaitTrue {
                viewModel.uiState.value.moveDay
                    ?.positions
                    ?.all { it.clearsConflict != null } == true
            }

            val sheet = checkNotNull(viewModel.uiState.value.moveDay)
            assertThat(sheet.positions.map { it.clearsConflict }).isEqualTo(listOf(false, false, true))
            assertThat(sheet.positions.map { it.unavailable }).isEqualTo(listOf(false, false, false))

            viewModel.callbacks.days.onReorder(sheet.dayId, sheet.positions.first().orderedDayIds)
            harness.awaitTrue { viewModel.uiState.value.sessionPill("upper") != null }
            assertThat(viewModel.uiState.value.recoveryCount).isEqualTo(1)
        }

    @Test
    fun refuseMoveDayMarksNewConflictPositionsUnavailableAndKeepsTheUndoPath() =
        runBlocking {
            data.preferences.setRecoveryMode(RecoveryMode.REFUSE)
            data.awaitWrites()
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
                assertThat(sheet.positions.map { it.clearsConflict }).isEqualTo(listOf(false, false, true))
                assertThat(sheet.positions.map { it.unavailable }).isEqualTo(listOf(true, false, false))
                val clearingPosition = sheet.positions.last()
                assertThat(clearingPosition.orderedDayIds).isEqualTo(listOf("day-1", "day-3", "day-2"))

                viewModel.callbacks.recovery.onMoveDayDismiss()
                viewModel.callbacks.days.onReorder(sheet.dayId, clearingPosition.orderedDayIds)
                harness.awaitTrue {
                    viewModel.uiState.value.items
                        .filterIsInstance<ProgramItem.Day>()
                        .map { it.key } == listOf("day-1", "day-3", "day-2")
                }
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

    @Test
    fun aRefusedBlockAddNeverCreatesAnOverlayOrPlanWriterCallButWarnSavesIt() =
        runBlocking {
            data.preferences.setRecoveryMode(RecoveryMode.REFUSE)
            data.awaitWrites()
            val recording = RecordingPlanEditing(data.planWriter)
            val refuse = viewModel(recording)
            refuse.uiState.onEach { }.launchIn(refuse.viewModelScope)
            harness.awaitTrue { refuse.uiState.value.loaded && refuse.uiState.value.recoveryCount == 1 }
            val newSession = makeDayThreeTraining(refuse)
            val writesBeforeRefusal = recording.writes.size

            refuse.callbacks.blocks.onAdd(newSession, "press", "press-option")

            harness.awaitTrue { refuse.uiState.value.refusal != null }
            data.awaitWrites()
            val refusal = checkNotNull(refuse.uiState.value.refusal)
            assertThat(refuse.uiState.value.undo).isNull()
            assertThat(refusal.conflict.let { Triple(it.muscleName, it.elapsedHours, it.requiredHours) })
                .isEqualTo(Triple("Chest", 24, 48))
            assertRefusedBlockUnchanged(refuse, recording, newSession, writesBeforeRefusal)

            val refusalId = refusal.id
            refuse.callbacks.recovery.onRecoveryModeSelect(refusalId, RecoveryMode.WARN)
            harness.awaitTrue {
                refuse.uiState.value.refusal
                    ?.recoveryMode == RecoveryMode.WARN
            }
            data.awaitWrites()
            assertThat(
                data.preferences
                    .observe()
                    .first()
                    ?.recoveryMode,
            ).isEqualTo(RecoveryMode.WARN)
            assertRefusedBlockUnchanged(refuse, recording, newSession, writesBeforeRefusal)
            refuse.callbacks.recovery.onRefusalDismiss(refusalId)

            refuse.callbacks.blocks.onAdd(newSession, "press", "press-option")

            harness.awaitTrue {
                refuse.uiState.value.recoveryCount == 2 &&
                    data
                        .storedPlan()
                        .dayOfSession(newSession)
                        ?.sessions
                        ?.single()
                        ?.blocks
                        ?.isNotEmpty() == true
            }
            assertThat(refuse.uiState.value.refusal).isNull()
            assertThat(recording.writes.size).isEqualTo(writesBeforeRefusal + 1)
            val storedBlock =
                checkNotNull(data.storedPlan().dayOfSession(newSession))
                    .sessions
                    .single()
                    .blocks
                    .single()
            assertThat(storedBlock.exerciseId).isEqualTo("press")
        }

    @Test
    fun changingMuscleTagsInRefuseFlagsTheNewConflictWithoutBlockingTheMasterDataWrite() =
        runBlocking {
            data.preferences.setRecoveryMode(RecoveryMode.REFUSE)
            data.awaitWrites()
            val viewModel = viewModel()
            viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
            val push = viewModel.session("push")
            push.onEach { }.launchIn(viewModel.viewModelScope)
            harness.awaitTrue { viewModel.uiState.value.loaded && viewModel.uiState.value.recoveryCount == 1 }

            val triceps = checkNotNull(data.storedNamed("Triceps"))
            val press = checkNotNull(data.exerciseRow("press"))
            data.update(press.copy(primaryMuscleId = triceps.id))
            data.awaitWrites()

            harness.awaitTrue {
                viewModel.uiState.value.recoveryCount == 1 &&
                    viewModel.uiState.value
                        .sessionPill("push")
                        ?.muscleName == "Triceps" &&
                    push.value.onlyBlockPill()?.muscleName == "Triceps"
            }
            assertThat(checkNotNull(data.exerciseRow("press")).primaryMuscleId).isEqualTo(triceps.id)
            assertThat(viewModel.uiState.value.refusal).isNull()
        }

    @Test
    fun aNewConflictFromSessionTimeIsRefusedBeforeItIsStored() =
        runBlocking {
            data.update(checkNotNull(data.storedNamed("Chest")).copy(recoverySeconds = 24.0 * 60 * 60))
            assertThat(data.planWriter.write("p", PlanEdit.SetSessionTime("upper", 18 * 60)).await()).isEqualTo(true)
            data.awaitWrites()
            data.preferences.setRecoveryMode(RecoveryMode.REFUSE)
            data.awaitWrites()
            val recording = RecordingPlanEditing(data.planWriter)
            val viewModel = viewModel(recording)
            viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
            harness.awaitTrue { viewModel.uiState.value.loaded && viewModel.uiState.value.recoveryCount == 0 }

            viewModel.callbacks.sessions.onTimeChange("push", 7 * 60)

            harness.awaitTrue { viewModel.uiState.value.refusal != null }
            assertThat(recording.writes).isEmpty()
            assertThat(checkNotNull(viewModel.uiState.value.refusal).conflict.elapsedHours).isEqualTo(13)
            assertThat(checkNotNull(data.storedPlan().session("push")).timeOfDayMinutes).isNull()
        }

    @Test
    fun aNewWrapAroundFromPhaseLengthIsRefusedBeforeItIsStored() =
        runBlocking {
            assertThat(data.planWriter.write("p", PlanEdit.DeleteBlock("push-block")).await()).isEqualTo(true)
            data.update(checkNotNull(data.storedNamed("Chest")).copy(recoverySeconds = 168.0 * 60 * 60))
            data.preferences.setRecoveryMode(RecoveryMode.REFUSE)
            data.awaitWrites()
            val recording = RecordingPlanEditing(data.planWriter)
            val viewModel = viewModel(recording)
            viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
            harness.awaitTrue { viewModel.uiState.value.loaded && viewModel.uiState.value.recoveryCount == 0 }

            viewModel.callbacks.phases.onLengthChange(
                "phase",
                dk.rohden.denz.domain.program.PhaseLength
                    .Repeat(4),
            )

            harness.awaitTrue { viewModel.uiState.value.refusal != null }
            assertThat(recording.writes).isEmpty()
            assertThat(checkNotNull(viewModel.uiState.value.refusal).conflict.previousRepetition).isEqualTo(true)
            assertThat(
                checkNotNull(
                    data
                        .storedPlan()
                        .phases
                        .single()
                        .length,
                ),
            ).isEqualTo(dk.rohden.denz.domain.program.PhaseLength.Once)
        }

    @Test
    fun changingTimeThatShortensAnExistingConflictKeepsItsIdentityAndIsAllowed() =
        runBlocking {
            assertThat(data.planWriter.write("p", PlanEdit.SetSessionTime("upper", 18 * 60)).await()).isEqualTo(true)
            assertThat(data.planWriter.write("p", PlanEdit.SetSessionTime("push", 7 * 60)).await()).isEqualTo(true)
            data.preferences.setRecoveryMode(RecoveryMode.REFUSE)
            data.awaitWrites()
            val recording = RecordingPlanEditing(data.planWriter)
            val viewModel = viewModel(recording)
            viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
            harness.awaitTrue { viewModel.uiState.value.loaded && viewModel.uiState.value.recoveryCount == 1 }

            viewModel.callbacks.sessions.onTimeChange("push", 6 * 60)

            harness.awaitTrue { data.storedPlan().session("push")?.timeOfDayMinutes == 6 * 60 }
            harness.awaitTrue {
                viewModel.uiState.value
                    .sessionPill("push")
                    ?.elapsedHours == 12
            }
            assertThat(recording.writes.size).isEqualTo(1)
            assertThat(viewModel.uiState.value.refusal).isNull()
            assertThat(
                viewModel.uiState.value
                    .sessionPill("push")
                    ?.elapsedHours,
            ).isEqualTo(12)
        }

    @Test
    fun fieldEditsAndUndoRemainUsableWithAnExistingConflictInRefuseMode() =
        runBlocking {
            data.preferences.setRecoveryMode(RecoveryMode.REFUSE)
            data.insertSets(setRow("push-set", "p", "push-block"))
            data.awaitWrites()
            val viewModel = viewModel()
            viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
            harness.awaitTrue { viewModel.uiState.value.loaded && viewModel.uiState.value.recoveryCount == 1 }

            viewModel.callbacks.blocks.onInlineOpen("push-block", InlineField.REPS)
            viewModel.callbacks.blocks.onInlineChange("10")
            viewModel.callbacks.blocks.onInlineClose()
            harness.settle()
            assertThat(checkNotNull(data.storedPlan().block("push-block")).sets.single().reps).isEqualTo(10)
            assertThat(viewModel.uiState.value.refusal).isNull()
            assertThat(viewModel.uiState.value.recoveryCount).isEqualTo(1)

            viewModel.callbacks.blocks.onRemove("push-block")
            harness.awaitTrue { viewModel.uiState.value.recoveryCount == 0 && viewModel.uiState.value.undo != null }
            val undo = checkNotNull(viewModel.uiState.value.undo)
            viewModel.callbacks.onUndo(undo.id)
            harness.awaitTrue { viewModel.uiState.value.recoveryCount == 1 }
            data.awaitWrites()

            assertThat(checkNotNull(data.storedPlan().block("push-block")).sets.single().reps).isEqualTo(10)
            assertThat(viewModel.uiState.value.refusal).isNull()
        }

    @Test
    fun startingAndCopyingAnExistingConflictInRefuseModeKeepsItUsable() =
        runBlocking {
            data.preferences.setRecoveryMode(RecoveryMode.REFUSE)
            data.awaitWrites()
            val original = viewModel()
            original.uiState.onEach { }.launchIn(original.viewModelScope)
            harness.awaitTrue { original.uiState.value.loaded && original.uiState.value.recoveryCount == 1 }

            original.callbacks.onStart()

            harness.awaitTrue {
                data.programRow("p")?.lifecycle == Lifecycle.Known.ACTIVE.code &&
                    original.uiState.value.recoveryCount == 1
            }
            assertThat(original.uiState.value.refusal).isNull()

            val copyId = checkNotNull(data.planWriter.copy("p").await())
            data.awaitWrites()
            val copy = viewModel(programId = copyId)
            copy.uiState.onEach { }.launchIn(copy.viewModelScope)
            harness.awaitTrue { copy.uiState.value.loaded && copy.uiState.value.recoveryCount == 1 }
            assertThat(checkNotNull(data.programRepository.observeTree(copyId).first()).lifecycle)
                .isEqualTo(Lifecycle.Known.DRAFT)
            assertThat(copy.uiState.value.refusal).isNull()

            copy.callbacks.onStart()

            harness.awaitTrue {
                data.programRow(copyId)?.lifecycle == Lifecycle.Known.ACTIVE.code &&
                    copy.uiState.value.recoveryCount == 1
            }
            assertThat(copy.uiState.value.refusal).isNull()
        }

    @Test
    fun importedConflictsAreFlaggedAndDoNotPassThroughTheRefuseGate() =
        runBlocking {
            data.preferences.setRecoveryMode(RecoveryMode.REFUSE)
            data.awaitWrites()
            val file = formatReaders.getValue(3)(portableResource("v3/program.denz.json"))
            val plan = data.importing.planner.plan(accepted(file))
            val receipt = checkNotNull((data.importing.writer.write(plan) as? ImportResult.Saved)?.receipt)
            data.update(checkNotNull(data.storedNamed("Chest")).copy(recoverySeconds = 72.0 * 60 * 60))
            data.awaitWrites()

            val imported = viewModel(programId = receipt.rootId)
            imported.uiState.onEach { }.launchIn(imported.viewModelScope)
            harness.awaitTrue { imported.uiState.value.loaded && imported.uiState.value.recoveryCount > 0 }

            assertThat(imported.uiState.value.refusal).isNull()
            assertThat(
                data.programRepository
                    .observeTree(receipt.rootId)
                    .first()
                    ?.name,
            ).isEqualTo("My split")
        }

    @Test
    fun offlineWithoutAnAccountStillShowsAndRefusesLocally() =
        runBlocking {
            val network = FakeNetworkMonitor().apply { online = false }
            assertThat(network.isOnline()).isEqualTo(false)
            data.preferences.setRecoveryMode(RecoveryMode.REFUSE)
            data.awaitWrites()
            val viewModel = viewModel()
            viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
            harness.awaitTrue { viewModel.uiState.value.loaded && viewModel.uiState.value.recoveryCount == 1 }
            val newSession = makeDayThreeTraining(viewModel)

            viewModel.callbacks.blocks.onAdd(newSession, "press", "press-option")

            harness.awaitTrue { viewModel.uiState.value.refusal != null }
            assertThat(viewModel.uiState.value.recoveryCount).isEqualTo(1)
            assertThat(
                checkNotNull(
                    data
                        .storedPlan()
                        .dayOfSession(newSession)
                        ?.sessions
                        ?.single(),
                ).blocks,
            ).isEmpty()
            assertThat(network.isOnline()).isEqualTo(false)
        }

    @Test
    fun undoRestoresAnExistingConflictInRefuseMode() =
        runBlocking {
            data.preferences.setRecoveryMode(RecoveryMode.REFUSE)
            data.awaitWrites()
            val viewModel = viewModel()
            viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
            harness.awaitTrue { viewModel.uiState.value.loaded && viewModel.uiState.value.recoveryCount == 1 }

            viewModel.callbacks.blocks.onRemove("push-block")

            harness.awaitTrue { viewModel.uiState.value.recoveryCount == 0 && viewModel.uiState.value.undo != null }
            data.awaitWrites()
            val undo = checkNotNull(viewModel.uiState.value.undo)
            viewModel.callbacks.onUndo(undo.id)
            harness.awaitTrue { viewModel.uiState.value.recoveryCount == 1 }
            data.awaitWrites()

            assertThat(checkNotNull(data.storedPlan().block("push-block")).exerciseId).isEqualTo("press")
            assertThat(viewModel.uiState.value.refusal).isNull()
        }

    private fun ProgramUiState.sessionPill(sessionId: String): RecoveryPillModel? =
        items
            .filterIsInstance<ProgramItem.Day>()
            .flatMap { it.sessions }
            .single { it.id == sessionId }
            .recoveryPill

    private fun ProgramUiState.sessionItem(sessionId: String): SessionItem =
        items
            .filterIsInstance<ProgramItem.Day>()
            .flatMap { it.sessions }
            .single { it.id == sessionId }

    private fun assertRefusedBlockUnchanged(
        viewModel: ProgramEditorViewModel,
        recording: RecordingPlanEditing,
        sessionId: String,
        expectedWrites: Int,
    ) {
        assertThat(recording.writes.size).isEqualTo(expectedWrites)
        assertThat(viewModel.uiState.value.recoveryCount).isEqualTo(1)
        assertThat(
            viewModel.uiState.value
                .sessionItem(sessionId)
                .exercises,
        ).isEqualTo(0)
        val stored =
            checkNotNull(
                data
                    .storedPlan()
                    .dayOfSession(sessionId)
                    ?.sessions
                    ?.single(),
            )
        assertThat(stored.blocks).isEmpty()
    }

    private fun SessionUiState.onlyBlockPill(): RecoveryPillModel? = blocks.singleOrNull()?.recoveryPill

    private fun RecoveryPillModel?.withoutDetails(): RecoveryPillModel? = this?.copy(conflicts = emptyList())

    private fun makeDayThreeTraining(viewModel: ProgramEditorViewModel): String {
        val day =
            viewModel.uiState.value.items
                .filterIsInstance<ProgramItem.Day>()
                .single { it.key == "day-3" }
        if (day.rest) viewModel.callbacks.days.onTraining("day-3")
        harness.awaitTrue {
            viewModel.uiState.value.items
                .filterIsInstance<ProgramItem.Day>()
                .single { it.key == "day-3" }
                .sessions
                .isNotEmpty()
        }
        return viewModel.uiState.value.items
            .filterIsInstance<ProgramItem.Day>()
            .single { it.key == "day-3" }
            .sessions
            .single()
            .id
    }

    private fun viewModel(
        editing: PlanEditing = data.planWriter,
        programId: String = "p",
    ): ProgramEditorViewModel =
        harness.register(
            "recovery-program-${models++}",
            ProgramEditorViewModel(
                data.programRepository,
                editing,
                data.recoveryInputsReader,
                SavedStateHandle(mapOf("programId" to programId)),
                UnconfinedTestDispatcher(),
                data.ids,
                data.gymSupport,
                data.planSharing,
                testWording(),
                data.localUserEdits,
                java.util.Optional.empty(),
                Clock.systemUTC(),
                data.scope,
            ),
        )

    private class RecordingPlanEditing(
        private val delegate: PlanEditing,
    ) : PlanEditing by delegate {
        val writes = mutableListOf<PlanEdit>()

        override fun write(
            programId: String,
            edit: PlanEdit,
        ): Deferred<Boolean> {
            writes += edit
            return delegate.write(programId, edit)
        }
    }
}
