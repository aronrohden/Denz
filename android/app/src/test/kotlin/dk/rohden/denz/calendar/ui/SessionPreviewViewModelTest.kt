package dk.rohden.denz.calendar.ui

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotEmpty
import assertk.assertions.isNotNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.program.start
import dk.rohden.denz.data.schedule.DayTicker
import dk.rohden.denz.data.schedule.ScheduleDay
import dk.rohden.denz.data.schedule.ScheduleRecoveryAdapter
import dk.rohden.denz.data.schedule.ScheduleRepository
import dk.rohden.denz.data.schedule.ScheduleResumeEvents
import dk.rohden.denz.data.schedule.ScheduleSnapshot
import dk.rohden.denz.data.schedule.ScheduleSource
import dk.rohden.denz.data.schedule.ScheduleWriter
import dk.rohden.denz.data.schedule.ScheduleZoneProvider
import dk.rohden.denz.data.schedule.WorkoutLogDestination
import dk.rohden.denz.data.schedule.WorkoutLoggingBridge
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.TargetField
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.Performed
import dk.rohden.denz.domain.schedule.PerformedState
import dk.rohden.denz.domain.schedule.ProgramRun
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.domain.schedule.ProjectionEntry
import dk.rohden.denz.domain.schedule.ScheduleProjector
import dk.rohden.denz.domain.schedule.SessionPosition
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.domain.schedule.SlotKey
import dk.rohden.denz.domain.schedule.StartAheadChoice
import dk.rohden.denz.schedule.ui.ScheduleActions
import dk.rohden.denz.schedule.ui.StartActions
import dk.rohden.denz.testing.FakeWorkoutLoggingBridge
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.SharingScopes
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.blockRow
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import dk.rohden.denz.testing.setRow
import dk.rohden.denz.testing.shownText
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
class SessionPreviewViewModelTest {
    private val data = MasterDataFixture()
    private val sharing = SharingScopes()
    private val harness = ViewModelHarness(data)
    private var viewModelNumber = 0
    private lateinit var runId: String
    private lateinit var bridge: RecordingWorkoutLoggingBridge

    @After
    fun close() {
        sharing.close(harness::runCurrent)
        harness.close()
        data.close()
    }

    @Test
    fun previewReadsTheCurrentReadOnlyPlanAndRefreshesAfterAnEdit() {
        setUpProgram()
        val viewModel = preview("legs", bridge)

        assertThat(viewModel.uiState.value.sessionName).isEqualTo("Legs")
        assertThat(viewModel.uiState.value.programName).isEqualTo("Strength")
        assertThat(viewModel.uiState.value.phaseName).isEqualTo("Base")
        assertThat(
            viewModel.uiState.value.status
                ?.name,
        ).isEqualTo("PLANNED")
        assertThat(viewModel.uiState.value.canStart).isTrue()
        assertThat(viewModel.uiState.value.canPush).isTrue()
        assertThat(viewModel.uiState.value.canSkip).isTrue()
        assertThat(viewModel.uiState.value.estimateMinutes).isEqualTo(1)
        assertThat(
            viewModel.uiState.value.blocks
                .single()
                .name,
        ).isNotNull()
        assertThat(
            viewModel.uiState.value.blocks
                .single()
                .summary.reps,
        ).isEqualTo("8")

        val edited =
            data.planWriter.write(
                "strength",
                PlanEdit.SetTargets("legs-block", TargetField.REPS, mapOf("legs-set" to 12.0)),
            )
        runBlocking { assertThat(edited.await()).isTrue() }
        harness.awaitTrue {
            viewModel.uiState.value.blocks
                .singleOrNull()
                ?.summary
                ?.reps == "12"
        }

        assertThat(
            viewModel.uiState.value.blocks
                .single()
                .summary.reps,
        ).isEqualTo("12")
    }

    @Test
    fun pushingASaturdaySessionFromPreviewShowsSundayUndoAndStoresTheDecision() {
        val today = LocalDate.now(data.clock)
        val saturday = today.with(TemporalAdjusters.next(DayOfWeek.SATURDAY))
        val sunday = saturday.plusDays(1)
        setUpProgram(startDay = saturday.minusDays(2))
        val viewModel = preview("legs", bridge)

        assertThat(viewModel.uiState.value.date).isEqualTo(saturday)
        viewModel.requestScheduleAction(push = true)
        harness.awaitTrue {
            viewModel.uiState.value.date == sunday &&
                viewModel.uiState.value.undoPrompt
                    ?.shownText() == "Applied: Pushed" &&
                liveDecisionKinds() == setOf("move_session")
        }

        assertThat(viewModel.uiState.value.date).isEqualTo(sunday)
        assertThat(
            viewModel.uiState.value.undoPrompt
                ?.shownText(),
        ).isEqualTo("Applied: Pushed")
        assertThat(liveDecisionKinds()).isEqualTo(setOf("move_session"))
    }

    @Test
    fun furtherAheadStartWaitsForAChoiceAndDismissalDoesNotStartOrWrite() {
        setUpProgram()
        val viewModel = preview("legs", bridge)

        viewModel.requestStart()
        harness.awaitTrue { viewModel.uiState.value.startAheadSheet != null }

        assertThat(
            viewModel.uiState.value.startAheadSheet
                ?.skippedOver
                ?.map { it.name },
        ).isEqualTo(listOf("Pull"))
        assertThat(bridge.starts).isEqualTo(emptyList())
        assertThat(liveDecisionKinds()).isEqualTo(emptySet())

        viewModel.dismissStartAhead()
        harness.awaitTrue { viewModel.uiState.value.startAheadSheet == null }

        assertThat(bridge.starts).isEqualTo(emptyList())
        assertThat(liveDecisionKinds()).isEqualTo(emptySet())
    }

    @Test
    fun startAheadChoiceIsStoredBeforeWorkoutLoggingStarts() {
        setUpProgram()
        val viewModel = preview("legs", bridge)
        val occurrence = OccurrenceKey(runId, SlotKey("base", 0, "legs-day"), "legs")

        viewModel.requestStart()
        harness.awaitTrue { viewModel.uiState.value.startAheadSheet != null }
        viewModel.confirmStartAhead(StartAheadChoice.SKIP_SKIPPED_OVER)
        harness.awaitTrue { bridge.starts.contains(occurrence) }

        assertThat(bridge.decisionKindsAtStart).isEqualTo(setOf("start_ahead", "skip_session"))
        assertThat(liveDecisionKinds()).isEqualTo(setOf("start_ahead", "skip_session"))
        assertThat(viewModel.uiState.value.startAheadSheet).isEqualTo(null)
    }

    @Test
    fun startingTheNextPlannedSessionEarlyNeedsNoScheduleDecision() {
        setUpProgram(startDay = LocalDate.now(data.clock).plusDays(1))
        val viewModel = preview("pull", bridge)
        val occurrence = OccurrenceKey(runId, SlotKey("base", 0, "pull-day"), "pull")

        assertThat(
            viewModel.uiState.value.status
                ?.name,
        ).isEqualTo("PLANNED")
        assertThat(viewModel.uiState.value.date).isEqualTo(LocalDate.now(data.clock).plusDays(1))
        assertThat(viewModel.uiState.value.canStart).isTrue()

        viewModel.requestStart()
        harness.awaitTrue { bridge.starts.isNotEmpty() || viewModel.uiState.value.startAheadSheet != null }

        assertThat(viewModel.uiState.value.startAheadSheet).isEqualTo(null)
        assertThat(bridge.starts).isEqualTo(listOf(occurrence))
        assertThat(liveDecisionKinds()).isEqualTo(emptySet())
    }

    @Test
    fun missedSessionCanBeSkippedButCannotStartOrBePushed() {
        val today = LocalDate.now(data.clock)
        setUpProgram()
        val missed =
            ProjectionEntry.Session(
                programId = "strength",
                programName = "Strength",
                date = today.minusDays(2),
                occurrence = OccurrenceKey(runId, SlotKey("base", 0, "legs-day"), "legs"),
                sessionId = "legs",
                name = "Legs",
                timeOfDayMinutes = null,
                status = SessionStatus.MISSED,
                position = SessionPosition("Strength", "base", "Base", 1, 1, 0, 3, 5),
                planOrder = 2,
            )
        val projection =
            Projection(
                programId = "strength",
                programName = "Strength",
                run = ProgramRun(runId, "strength", data.clock.instant(), today.minusDays(4)),
                entries = listOf(missed),
                currentPhaseId = "base",
                endDate = today,
                isComplete = false,
            )
        val source =
            object : ScheduleSource {
                override fun observeProjections(horizonDays: Long): Flow<ScheduleSnapshot> =
                    kotlinx.coroutines.flow.flowOf(
                        ScheduleSnapshot(ScheduleDay(today, ZoneOffset.UTC), listOf(projection)),
                    )
            }
        val viewModel = previewWithSource("legs", bridge, source, scheduleRepository(bridge))

        assertThat(
            viewModel.uiState.value.status
                ?.name,
        ).isEqualTo("MISSED")
        assertThat(viewModel.uiState.value.canStart).isFalse()
        assertThat(viewModel.uiState.value.canPush).isFalse()
        assertThat(viewModel.uiState.value.canSkip).isTrue()

        viewModel.requestStart()
        harness.runCurrent()

        assertThat(bridge.starts).isEqualTo(emptyList())
        assertThat(viewModel.uiState.value.startAheadSheet).isEqualTo(null)
        assertThat(liveDecisionKinds()).isEqualTo(emptySet())
    }

    @Test
    fun activeWorkoutHidesStartAndRejectsAStartRequest() {
        setUpProgram(activeWorkout = true)
        val viewModel = preview("pull", bridge)

        assertThat(viewModel.uiState.value.canStart).isFalse()

        viewModel.requestStart()
        harness.runCurrent()

        assertThat(bridge.starts).isEqualTo(emptyList())
        assertThat(viewModel.uiState.value.startAheadSheet).isEqualTo(null)
        assertThat(liveDecisionKinds()).isEqualTo(emptySet())
    }

    @Test
    fun previewWarnsAboutRecoveryAtTheActualStartInstant() {
        setUpProgram()
        runBlocking {
            data.preferences.setRecoveryMode(RecoveryMode.WARN)
            data.awaitWrites()
        }
        val previousDay = LocalDate.now(data.clock).minusDays(1)
        bridge =
            RecordingWorkoutLoggingBridge(
                data,
                "strength",
                listOf(
                    Performed(
                        occurrence = null,
                        programId = "other",
                        logId = "previous-workout",
                        startedAt = data.clock.instant().minus(Duration.ofHours(24)),
                        zoneId = ZoneOffset.UTC.id,
                        state = PerformedState.COMPLETED,
                        displayName = "Previous workout",
                        programName = "Other",
                        exerciseIds = setOf("press"),
                    ),
                ),
            )
        val repository = scheduleRepository(bridge)
        val adapter =
            ScheduleRecoveryAdapter(
                data.programRepository,
                data.recoveryInputsReader,
                bridge,
                kotlinx.coroutines.Dispatchers.Unconfined,
                dk.rohden.denz.domain.recovery.RecoveryExecutionCheck::check,
            )
        val viewModel = preview("legs", bridge, repository, adapter)
        val warning = viewModel.uiState.value.recoveryWarning

        assertThat(warning).isNotNull()
        assertThat(warning?.muscleName).isEqualTo("Chest")
        assertThat(warning?.elapsedHours).isEqualTo(24)
        assertThat(warning?.requiredHours).isEqualTo(48)
        assertThat(warning?.conflicts?.single()?.otherDate).isEqualTo(previousDay)
    }

    @Test
    fun aPreviewOfAnOccurrenceTheScheduleNoLongerHasIsMissingAndDoesNothing() {
        setUpProgram()

        val viewModel = preview("gone", bridge, expectMissing = true)

        assertThat(viewModel.uiState.value.canStart).isFalse()
        assertThat(viewModel.uiState.value.canPush).isFalse()
        assertThat(viewModel.uiState.value.canSkip).isFalse()

        viewModel.requestStart()
        viewModel.requestScheduleAction(push = false)
        harness.runCurrent()

        assertThat(bridge.starts).isEqualTo(emptyList())
        assertThat(liveDecisionKinds()).isEqualTo(emptySet())
    }

    @Test
    fun theSessionIsSearchedAwayFromTheMainThread() {
        val today = LocalDate.now(data.clock)
        setUpProgram()
        val entry =
            ProjectionEntry.Session(
                programId = "strength",
                programName = "Strength",
                date = today,
                occurrence = OccurrenceKey(runId, SlotKey("base", 0, "legs-day"), "legs"),
                sessionId = "legs",
                name = "Legs",
                timeOfDayMinutes = null,
                status = SessionStatus.TODAY,
                position = SessionPosition("Strength", "base", "Base", 1, 1, 0, 3, 5),
                planOrder = 0,
            )
        val readers = CopyOnWriteArrayList<Thread>()
        val entries =
            object : AbstractList<ProjectionEntry>() {
                override val size = 1

                override fun get(index: Int): ProjectionEntry {
                    readers += Thread.currentThread()
                    return entry
                }
            }
        val run = ProgramRun(runId, "strength", data.clock.instant(), today)
        val projection = Projection("strength", "Strength", run, entries, "base", today, false)
        val source =
            object : ScheduleSource {
                override fun observeProjections(horizonDays: Long): Flow<ScheduleSnapshot> =
                    kotlinx.coroutines.flow.flowOf(
                        ScheduleSnapshot(ScheduleDay(today, ZoneOffset.UTC), listOf(projection)),
                    )
            }

        previewWithSource("legs", bridge, source, scheduleRepository(bridge))

        // The harness runs the main dispatcher on this thread.
        assertThat(readers).isNotEmpty()
        assertThat(readers.none { it === Thread.currentThread() }).isTrue()
    }

    private fun setUpProgram(
        startDay: LocalDate = LocalDate.now(data.clock),
        activeWorkout: Boolean = false,
    ) {
        data.seed()
        data.addChestExercise("press", "Bench press")
        data.insert(programRow("strength", "Strength"))
        data.insertPhases(phaseRow("base", "strength", name = "Base"))
        data.insertDays(dayRow("pull-day", "strength", "base", position = 0))
        data.insertDays(dayRow("rest-one", "strength", "base", position = 1, rest = true))
        data.insertDays(dayRow("legs-day", "strength", "base", position = 2))
        data.insertDays(dayRow("rest-two", "strength", "base", position = 3, rest = true))
        data.insertDays(dayRow("next-day", "strength", "base", position = 4))
        data.insertSessions(sessionRow("pull", "strength", "pull-day", name = "Pull"))
        data.insertSessions(sessionRow("legs", "strength", "legs-day", name = "Legs"))
        data.insertSessions(sessionRow("next", "strength", "next-day", name = "Next"))
        data.insertBlocks(blockRow("legs-block", "strength", "legs", "press"))
        data.insertSets(setRow("legs-set", "strength", "legs-block"))
        runBlocking { assertThat(data.planWriter.start("strength", startDay).await()).isTrue() }
        runId =
            runBlocking {
                data.database
                    .programRunDao()
                    .findLiveForProgram("strength")
                    .single()
                    .id
            }
        bridge = RecordingWorkoutLoggingBridge(data, "strength", activeWorkout = activeWorkout)
    }

    private fun preview(
        sessionId: String,
        workoutLogging: RecordingWorkoutLoggingBridge,
        schedules: ScheduleRepository = scheduleRepository(workoutLogging),
        recoveryAdapter: ScheduleRecoveryAdapter? = null,
        expectMissing: Boolean = false,
    ): SessionPreviewViewModel =
        previewWithSource(sessionId, workoutLogging, schedules, schedules, recoveryAdapter, expectMissing)

    private fun previewWithSource(
        sessionId: String,
        workoutLogging: RecordingWorkoutLoggingBridge,
        source: ScheduleSource,
        schedules: ScheduleRepository,
        recoveryAdapter: ScheduleRecoveryAdapter? = null,
        expectMissing: Boolean = false,
    ): SessionPreviewViewModel {
        val scheduleActions =
            ScheduleActions(
                schedules,
                ScheduleWriter(data.database, data.queue, data.clock, data.planWriter),
                data.clock,
                data.ids,
                data.scope,
                recoveryAdapter,
            )
        val viewModel =
            harness.register(
                "session-preview-${viewModelNumber++}",
                SessionPreviewViewModel(
                    SavedStateHandle(
                        mapOf(
                            "runId" to runId,
                            "phaseId" to "base",
                            "iteration" to 0,
                            "dayId" to "$sessionId-day",
                            "sessionId" to sessionId,
                        ),
                    ),
                    source,
                    data.programRepository,
                    workoutLogging,
                    scheduleActions,
                    StartActions(workoutLogging, scheduleActions),
                    recoveryAdapter,
                    data.clock,
                    kotlinx.coroutines.Dispatchers.Default,
                ),
            )
        viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
        harness.awaitTrue {
            viewModel.uiState.value.loaded && viewModel.uiState.value.missing == expectMissing
        }
        return viewModel
    }

    private fun scheduleRepository(workoutLogging: WorkoutLoggingBridge) =
        ScheduleRepository(
            database = data.database,
            programs = data.programRepository,
            ticker =
                DayTicker(
                    ApplicationProvider.getApplicationContext(),
                    data.clock,
                    kotlinx.coroutines.Dispatchers.Default,
                    ScheduleZoneProvider { ZoneOffset.UTC },
                    ScheduleResumeEvents { {} },
                ),
            workoutLogging = workoutLogging,
            dispatcher = kotlinx.coroutines.Dispatchers.Default,
            calculateProjection =
                { skeleton, run, today, horizon, zone, decisions, performed ->
                    ScheduleProjector.project(skeleton, run, today, horizon, zone, decisions, performed)
                },
            sharingScope = sharing.create(),
        )

    private fun liveDecisionKinds() =
        runBlocking {
            data.database
                .scheduleDecisionDao()
                .findLiveForProgram("strength")
                .map { it.kind }
                .toSet()
        }

    private class RecordingWorkoutLoggingBridge(
        private val data: MasterDataFixture,
        private val programId: String,
        initialPerformed: List<Performed> = emptyList(),
        activeWorkout: Boolean = false,
    ) : WorkoutLoggingBridge {
        private val delegate = FakeWorkoutLoggingBridge(initialPerformed)

        init {
            delegate.activeWorkout.value = activeWorkout
        }

        var decisionKindsAtStart: Set<String> = emptySet()
            private set

        val starts get() = delegate.starts

        override val activeWorkout = delegate.activeWorkout

        override val canStart = delegate.canStart

        override fun observePerformed(runIds: Set<String>) = delegate.observePerformed(runIds)

        override fun observePerformedInRange(
            fromEpochDay: Long,
            throughEpochDay: Long,
        ) = delegate.observePerformedInRange(fromEpochDay, throughEpochDay)

        override suspend fun start(occurrence: OccurrenceKey): String {
            decisionKindsAtStart =
                data.database
                    .scheduleDecisionDao()
                    .findLiveForProgram(programId)
                    .map { it.kind }
                    .toSet()
            return delegate.start(occurrence)
        }

        override fun logDestination(logId: String): WorkoutLogDestination? = delegate.logDestination(logId)
    }
}
