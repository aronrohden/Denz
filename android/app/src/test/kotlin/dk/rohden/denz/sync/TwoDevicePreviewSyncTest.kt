package dk.rohden.denz.sync

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.calendar.ui.SessionPreviewViewModel
import dk.rohden.denz.data.schedule.ScheduleWriter
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.program.Block
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.PlanSet
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.program.TargetField
import dk.rohden.denz.domain.schedule.ProjectionEntry
import dk.rohden.denz.schedule.ui.ScheduleActions
import dk.rohden.denz.schedule.ui.StartActions
import dk.rohden.denz.testing.FakeWorkoutLoggingBridge
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.SyncedLibrary
import dk.rohden.denz.testing.ViewModelHarness
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.UUID

/** An already-open session preview follows plan data received from another device. */
@RunWith(RobolectricTestRunner::class)
internal class TwoDevicePreviewSyncTest : TwoDeviceSyncFixture() {
    @Test
    fun anOpenPreviewRefreshesAfterAPlanEditArrivesThroughSync() =
        runTest {
            signInBoth()
            val plan = preparePreviewPlan()
            sync(phone, tablet)

            val target =
                projection(
                    tablet,
                    plan.programId,
                    plan.today,
                ).sessions.single { it.sessionId == plan.sessionId }
            val harness = ViewModelHarness {}
            try {
                val preview = openPreview(target, harness)
                harness.awaitTrue { preview.uiState.value.loaded && !preview.uiState.value.missing }
                assertThat(
                    preview.uiState.value.blocks
                        .single()
                        .summary.reps,
                ).isEqualTo("8")

                assertThat(
                    planWriter(phone)
                        .write(
                            plan.programId,
                            PlanEdit.SetTargets(
                                "preview-sync-block",
                                TargetField.REPS,
                                mapOf("preview-sync-set" to 12.0),
                            ),
                        ).await(),
                ).isEqualTo(true)
                sync(phone, tablet)
                harness.awaitTrue {
                    preview.uiState.value.blocks
                        .singleOrNull()
                        ?.summary
                        ?.reps == "12"
                }

                assertThat(
                    preview.uiState.value.blocks
                        .single()
                        .summary.reps,
                ).isEqualTo("12")
            } finally {
                harness.close()
            }
        }

    private suspend fun preparePreviewPlan(): SyncedPreviewPlan {
        val phoneLibrary = SyncedLibrary(phone)
        val tabletLibrary = SyncedLibrary(tablet)
        phoneLibrary.seed()
        tabletLibrary.seed()
        phoneLibrary.await()
        tabletLibrary.await()
        val today = today(phone)
        val programId = createScheduledProgram(phone, today)
        val session =
            checkNotNull(programRepository(phone).observeTree(programId).first())
                .phases
                .single()
                .days
                .first()
                .sessions
                .single()
        insertPreviewBlock(programId, session.id)
        return SyncedPreviewPlan(today, programId, session.id)
    }

    private suspend fun insertPreviewBlock(
        programId: String,
        sessionId: String,
    ) {
        val block =
            Block(
                id = "preview-sync-block",
                exerciseId = MasterDataFixture.exerciseId("chest_press"),
                exercise = null,
                optionId = null,
                effectiveOptionId = null,
                notes = null,
                customised = false,
                sets = listOf(PlanSet("preview-sync-set", SetKind.Known.WORKING, 8, null, null, null, null, null)),
            )
        assertThat(
            planWriter(phone).write(programId, PlanEdit.InsertBlock(sessionId, block, 0)).await(),
        ).isEqualTo(true)
    }

    private fun openPreview(
        target: ProjectionEntry.Session,
        harness: ViewModelHarness,
    ): SessionPreviewViewModel {
        val workoutLogging = FakeWorkoutLoggingBridge()
        val schedules = scheduleRepository(tablet, workoutLogging)
        val scheduleActions =
            ScheduleActions(
                schedules,
                ScheduleWriter(tablet.fixture.database, tablet.fixture.queue, tablet.clock, planWriter(tablet)),
                tablet.clock,
                IdGenerator { UUID.randomUUID().toString() },
                tablet.fixture.scope,
            )
        return harness
            .register(
                "synced-session-preview",
                SessionPreviewViewModel(
                    savedState =
                        SavedStateHandle(
                            mapOf(
                                "runId" to target.occurrence.runId,
                                "phaseId" to target.occurrence.slot.phaseId,
                                "iteration" to target.occurrence.slot.iteration,
                                "dayId" to target.occurrence.slot.dayId,
                                "sessionId" to target.sessionId,
                            ),
                        ),
                    schedules = schedules,
                    programs = programRepository(tablet),
                    workoutLogging = workoutLogging,
                    scheduleActions = scheduleActions,
                    startActions = StartActions(workoutLogging, scheduleActions),
                    clock = tablet.clock,
                    dispatcher = kotlinx.coroutines.Dispatchers.Default,
                ),
            ).also { it.uiState.onEach { }.launchIn(it.viewModelScope) }
    }

    private data class SyncedPreviewPlan(
        val today: java.time.LocalDate,
        val programId: String,
        val sessionId: String,
    )
}
