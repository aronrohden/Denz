package dk.rohden.denz.programs.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNull
import dk.rohden.denz.data.program.PlanEditing
import dk.rohden.denz.domain.portable.PortableFileV3
import dk.rohden.denz.domain.portable.RoutineDayV3
import dk.rohden.denz.domain.portable.formatReaders
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.block
import dk.rohden.denz.domain.program.session
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.portable.data.ImportResult
import dk.rohden.denz.recovery.ui.RecoveryPillModel
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.accepted
import dk.rohden.denz.testing.blockRow
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.portableResource
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import dk.rohden.denz.testing.testWording
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@OptIn(ExperimentalCoroutinesApi::class)
class RecoveryProgramRecoveryViewModelTest {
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
    fun swappingAnExerciseThatKeepsAnExistingConflictIsStillAllowedInRefuseMode() =
        runBlocking<Unit> {
            data.addChestExercise("pushup", "Push-Up")
            data.preferences.setRecoveryMode(RecoveryMode.REFUSE)
            data.awaitWrites()
            val recording = RecordingPlanEditing(data.planWriter)
            val viewModel = viewModel(recording)
            viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
            harness.awaitTrue { viewModel.uiState.value.loaded && viewModel.uiState.value.recoveryCount == 1 }

            viewModel.callbacks.blocks.onSwap("push-block", "pushup", "pushup-option")

            harness.awaitTrue { data.storedPlan().block("push-block")?.exerciseId == "pushup" }
            assertThat(viewModel.uiState.value.refusal).isNull()
            assertThat(viewModel.uiState.value.recoveryCount).isEqualTo(1)
            assertThat(recording.writes.single()).isInstanceOf(PlanEdit.SwapExercise::class)
        }

    @Test
    fun editorShowsRecoveryForUnknownPhaseLengthAndInvalidSessionTime() =
        runBlocking<Unit> {
            data.database.openHelper.writableDatabase.execSQL(
                "UPDATE program_phase SET length_kind = ?, repeat_count = NULL WHERE id = ?",
                arrayOf<Any>("future-length", "phase"),
            )
            data.database.openHelper.writableDatabase.execSQL(
                "UPDATE program_session SET time_of_day_minutes = ? WHERE id = ?",
                arrayOf<Any>(24 * 60, "upper"),
            )
            val stored = checkNotNull(data.programRepository.observeTree("p").first())
            assertThat(stored.phases.single().length).isEqualTo(PhaseLength.Unknown("future-length"))
            assertThat(stored.session("upper")?.timeOfDayMinutes).isEqualTo(24 * 60)

            val viewModel = viewModel()
            viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
            val session = viewModel.session("upper")
            session.onEach { }.launchIn(viewModel.viewModelScope)
            harness.awaitTrue { viewModel.uiState.value.loaded && viewModel.uiState.value.recoveryCount == 1 }

            assertThat(
                viewModel.uiState.value
                    .sessionPill("push")
                    ?.elapsedHours,
            ).isEqualTo(24)
            assertThat(session.value.timeOfDayMinutes).isNull()
        }

    @Test
    fun removingTheLastConflictingBlockDoesNotEmitAnEmptySessionWithItsOldPill() =
        runBlocking {
            val viewModel = viewModel()
            val session = viewModel.session("push")
            viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
            session.onEach { }.launchIn(viewModel.viewModelScope)
            harness.awaitTrue {
                viewModel.uiState.value.loaded &&
                    viewModel.uiState.value.sessionPill("push") != null &&
                    session.value.onlyBlockPill() != null
            }
            val inconsistentEmissions = mutableListOf<Boolean>()
            viewModel.uiState
                .onEach { state ->
                    inconsistentEmissions += session.value.blocks.isEmpty() && state.sessionPill("push") != null
                }.launchIn(viewModel.viewModelScope)
            session
                .onEach { state ->
                    inconsistentEmissions +=
                        state.blocks.isEmpty() && viewModel.uiState.value.sessionPill("push") != null
                }.launchIn(viewModel.viewModelScope)

            viewModel.callbacks.blocks.onRemove("push-block")

            harness.awaitTrue {
                session.value.blocks.isEmpty() && viewModel.uiState.value.sessionPill("push") == null
            }
            data.awaitWrites()
            val stored = checkNotNull(data.programRepository.observeTree("p").first())
            assertThat(checkNotNull(stored.session("push")).blocks).isEmpty()
            assertThat(inconsistentEmissions.any { it }).isEqualTo(false)
        }

    @Test
    fun swappingToADifferentMuscleClearsBothSessionAndBlockPills() =
        runBlocking {
            data.addChestExercise("extension", "Triceps Extension")
            data.update(
                checkNotNull(data.exerciseRow("extension")).copy(
                    primaryMuscleId = MasterDataFixture.defaultId("triceps"),
                ),
            )
            data.preferences.setRecoveryMode(RecoveryMode.REFUSE)
            data.awaitWrites()
            val viewModel = viewModel()
            val session = viewModel.session("push")
            viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
            session.onEach { }.launchIn(viewModel.viewModelScope)
            harness.awaitTrue {
                viewModel.uiState.value.loaded &&
                    viewModel.uiState.value.sessionPill("push") != null &&
                    session.value.onlyBlockPill() != null
            }

            viewModel.callbacks.blocks.onSwap("push-block", "extension", "extension-option")

            harness.awaitTrue {
                viewModel.uiState.value.sessionPill("push") == null &&
                    session.value.blocks
                        .singleOrNull()
                        ?.recoveryPill == null &&
                    session.value.blocks
                        .singleOrNull()
                        ?.name
                        ?.movement == "Triceps Extension"
            }
            data.awaitWrites()
            val stored = checkNotNull(data.programRepository.observeTree("p").first())
            assertThat(stored.block("push-block")?.exerciseId).isEqualTo("extension")
            assertThat(viewModel.uiState.value.sessionPill("push")).isNull()
            assertThat(session.value.onlyBlockPill()).isNull()
        }

    @Test
    fun movingADayShortensAnExistingConflictInRefuseModeAndSavesTheUpdatedPill() =
        runBlocking {
            assertThat(
                data.planWriter.write("p", PlanEdit.Reorder("phase", listOf("day-1", "day-3", "day-2"))).await(),
            ).isEqualTo(true)
            data.update(checkNotNull(data.storedNamed("Chest")).copy(recoverySeconds = 72.0 * 60 * 60))
            data.preferences.setRecoveryMode(RecoveryMode.REFUSE)
            data.awaitWrites()
            val viewModel = viewModel()
            viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
            harness.awaitTrue {
                viewModel.uiState.value.loaded && viewModel.uiState.value
                    .sessionPill("push")
                    ?.elapsedHours == 48
            }
            val pill = checkNotNull(viewModel.uiState.value.sessionPill("push"))

            viewModel.callbacks.recovery.onMoveDay(pill)
            harness.awaitTrue {
                viewModel.uiState.value.moveDay
                    ?.positions
                    ?.all { it.clearsConflict != null } == true
            }
            val sheet = checkNotNull(viewModel.uiState.value.moveDay)
            val shorterPosition = sheet.positions[1]
            assertThat(shorterPosition.unavailable).isEqualTo(false)
            assertThat(shorterPosition.clearsConflict).isEqualTo(false)
            assertThat(shorterPosition.orderedDayIds).isEqualTo(listOf("day-1", "day-2", "day-3"))

            viewModel.callbacks.recovery.onMoveDayDismiss()
            viewModel.callbacks.days.onReorder(sheet.dayId, shorterPosition.orderedDayIds)
            harness.awaitTrue {
                viewModel.uiState.value.sessionPill("push")?.let {
                    it.elapsedHours == 24 && it.requiredHours == 72
                } == true
            }
            data.awaitWrites()
            val stored = checkNotNull(data.programRepository.observeTree("p").first())
            assertThat(
                stored.phases
                    .single()
                    .days
                    .map { it.id },
            ).isEqualTo(listOf("day-1", "day-2", "day-3"))
            assertThat(
                viewModel.uiState.value
                    .sessionPill("push")
                    ?.withoutDetails(),
            ).isEqualTo(RecoveryPillModel("Chest", 24, 72, 0))
        }

    @Test
    fun aRecoveryPeriodChangeWhileTheEditorIsOpenInRefuseFlagsDayThree() =
        runBlocking {
            data.update(checkNotNull(data.storedNamed("Chest")).copy(recoverySeconds = 24.0 * 60 * 60))
            data.preferences.setRecoveryMode(RecoveryMode.REFUSE)
            data.awaitWrites()
            val viewModel = viewModel()
            viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
            harness.awaitTrue { viewModel.uiState.value.loaded && viewModel.uiState.value.recoveryCount == 0 }
            val dayThreeSession = makeDayThreeTraining(viewModel)
            viewModel.callbacks.blocks.onAdd(dayThreeSession, "press", "press-option")
            harness.awaitTrue {
                data
                    .storedPlan()
                    .session(dayThreeSession)
                    ?.blocks
                    ?.singleOrNull()
                    ?.exerciseId == "press" &&
                    viewModel.uiState.value.sessionPill(dayThreeSession) == null
            }

            data.update(checkNotNull(data.storedNamed("Chest")).copy(recoverySeconds = 72.0 * 60 * 60))
            data.awaitWrites()

            harness.awaitTrue {
                viewModel.uiState.value.sessionPill(dayThreeSession)?.let {
                    it.elapsedHours == 24 && it.requiredHours == 72
                } == true
            }
            val stored = checkNotNull(data.programRepository.observeTree("p").first())
            assertThat(
                stored
                    .session(dayThreeSession)
                    ?.blocks
                    ?.singleOrNull()
                    ?.exerciseId,
            ).isEqualTo("press")
            assertThat(checkNotNull(data.storedNamed("Chest")).recoverySeconds).isEqualTo(72.0 * 60 * 60)
            assertThat(viewModel.uiState.value.refusal).isNull()
        }

    @Test
    fun aColdUnsubscribedRecoveryInputFlowRefusesWithinTheGateTimeout() =
        runBlocking {
            data.update(checkNotNull(data.storedNamed("Chest")).copy(recoverySeconds = 24.0 * 60 * 60))
            assertThat(data.planWriter.write("p", PlanEdit.SetSessionTime("upper", 18 * 60)).await())
                .isEqualTo(true)
            data.preferences.setRecoveryMode(RecoveryMode.REFUSE)
            data.awaitWrites()
            val before = checkNotNull(data.programRepository.observeTree("p").first())
            val gate = RecoveryRefusalGate(RecoveryEvaluator(), { data.recoveryInputsReader.observe() }, { Locale.US })

            val refusal =
                withTimeout(5_000) {
                    gate.refusalFor(before, PlanEdit.SetSessionTime("push", 7 * 60), promptId = 19)
                }

            assertThat(checkNotNull(refusal).id).isEqualTo(19)
            assertThat(refusal.conflict.elapsedHours).isEqualTo(13)
            assertThat(refusal.recoveryMode).isEqualTo(RecoveryMode.REFUSE)
        }

    @Test
    fun importedConflictsAreFlaggedAndDoNotPassThroughTheRefuseGate() =
        runBlocking {
            data.preferences.setRecoveryMode(RecoveryMode.REFUSE)
            data.awaitWrites()
            val plan = data.importing.planner.plan(accepted(programFileWithChestOnTwoDaysInARow()))
            val receipt = checkNotNull((data.importing.writer.write(plan) as? ImportResult.Saved)?.receipt)
            data.awaitWrites()
            val stored = checkNotNull(data.programRepository.observeTree(receipt.rootId).first())
            val days = stored.phases.single().days
            assertThat(stored.name).isEqualTo("My split")
            assertThat(days.map { day -> day.sessions.map { it.name to it.blocks.size } })
                .isEqualTo(listOf(listOf("Push" to 3), listOf("Push again" to 1), emptyList()))

            val imported = viewModel(programId = receipt.rootId)
            imported.uiState.onEach { }.launchIn(imported.viewModelScope)
            harness.awaitTrue { imported.uiState.value.loaded && imported.uiState.value.recoveryCount > 0 }

            val flagged = days[1].sessions.single().id
            assertThat(
                imported.uiState.value
                    .sessionPill(flagged)
                    ?.withoutDetails(),
            ).isEqualTo(RecoveryPillModel("Chest", 24, 48, 0))
            assertThat(imported.uiState.value.recoveryCount).isEqualTo(1)
            assertThat(imported.uiState.value.refusal).isNull()
        }

    /** The committed program with a chest session on the day after "Push", then a rest day, run once. */
    private fun programFileWithChestOnTwoDaysInARow(): PortableFileV3 {
        val file = formatReaders.getValue(3)(portableResource("v3/program.denz.json"))
        val push = file.sessions.single()
        val squeeze = file.exerciseBlocks.single { it.exercise == "x3" }
        val base = file.routines.single()
        return file.copy(
            exerciseBlocks = file.exerciseBlocks + squeeze.copy(ref = "b4"),
            sessions = file.sessions + push.copy(ref = "s2", name = "Push again", blocks = listOf("b4")),
            routines =
                listOf(
                    base.copy(
                        length = "once",
                        repeatCount = null,
                        days =
                            listOf(
                                RoutineDayV3(rest = false, sessions = listOf(push.ref)),
                                RoutineDayV3(rest = false, sessions = listOf("s2")),
                                RoutineDayV3(rest = true),
                            ),
                    ),
                ),
        )
    }

    private fun viewModel(
        editing: PlanEditing = data.planWriter,
        programId: String = "p",
    ): ProgramEditorViewModel =
        harness.register(
            "recovery-validation-${models++}",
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
                clock = Clock.systemUTC(),
                applicationScope = data.scope,
            ),
        )

    private fun ProgramUiState.sessionPill(sessionId: String): RecoveryPillModel? =
        items
            .filterIsInstance<ProgramItem.Day>()
            .flatMap { it.sessions }
            .single { it.id == sessionId }
            .recoveryPill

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
