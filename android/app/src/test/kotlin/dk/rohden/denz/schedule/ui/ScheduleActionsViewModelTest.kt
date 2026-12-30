package dk.rohden.denz.schedule.ui

import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isTrue
import dk.rohden.denz.calendar.ui.CalendarAgendaRow
import dk.rohden.denz.calendar.ui.CalendarViewModel
import dk.rohden.denz.data.program.start
import dk.rohden.denz.data.schedule.DayTicker
import dk.rohden.denz.data.schedule.NoWorkoutLogging
import dk.rohden.denz.data.schedule.ScheduleRecoveryAdapter
import dk.rohden.denz.data.schedule.ScheduleRepository
import dk.rohden.denz.data.schedule.ScheduleResumeEvents
import dk.rohden.denz.data.schedule.ScheduleWriter
import dk.rohden.denz.data.schedule.ScheduleZoneProvider
import dk.rohden.denz.data.schedule.WorkoutLoggingBridge
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.recovery.RecoveryExecutionCheck
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.Performed
import dk.rohden.denz.domain.schedule.PerformedState
import dk.rohden.denz.domain.schedule.ScheduleIntent
import dk.rohden.denz.domain.schedule.ScheduleProjector
import dk.rohden.denz.domain.schedule.ScheduleScope
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.domain.schedule.SlotKey
import dk.rohden.denz.domain.schedule.StartAheadChoice
import dk.rohden.denz.testing.FakeWorkoutLoggingBridge
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.SharingScopes
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.blockRow
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.memoryDevicePreferences
import dk.rohden.denz.testing.observeForRun
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import dk.rohden.denz.testing.shownText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class ScheduleActionsViewModelTest {
    private val data = MasterDataFixture()
    private val sharing = SharingScopes()
    private val viewModels = ViewModelHarness(data)
    private val writeScheduler = TestCoroutineScheduler()
    private val writeScope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(writeScheduler))

    @After
    fun close() {
        writeScheduler.advanceUntilIdle()
        writeScope.cancel()
        sharing.close(viewModels::runCurrent)
        viewModels.close()
        data.close()
    }

    @Test
    fun twoCalendarViewModelsSeeTheOptimisticPushAndItsUndo() {
        val today = LocalDate.now(data.clock)
        val pair = createCalendarPair(today)
        val initialDates = listOf("Push" to today, "Pull" to today.plusDays(1))
        awaitPairDates(pair, initialDates)

        val receipt =
            checkNotNull(
                pair.first.applyScheduleIntent(
                    "strength",
                    ScheduleIntent.Push(
                        OccurrenceKey(pair.runId, SlotKey("base", 0, "day"), "push"),
                        ScheduleScope.SESSION,
                    ),
                ),
            )

        assertOptimisticPush(pair, today, receipt)
        assertThat(completeQueuedWrite(receipt.completion)).isTrue()
        val decisionId = liveDecisionIds(pair.runId).single()
        val undoCompletion = checkNotNull(pair.actions.undo(receipt.prompt.id))
        assertUndoOverlay(pair, today)
        assertThat(completeQueuedWrite(undoCompletion)).isTrue()
        assertScheduleDecisionTombstoned(decisionId)
    }

    @Test
    fun newerDecisionReplacesUndoPromptWithoutUndoingTheEarlierDecision() {
        val today = LocalDate.now(data.clock)
        val pair = createCalendarPair(today)
        val pushOccurrence = OccurrenceKey(pair.runId, SlotKey("base", 0, "day"), "push")
        val pullOccurrence = OccurrenceKey(pair.runId, SlotKey("base", 0, "day-2"), "pull")
        awaitPairDates(pair, listOf("Push" to today, "Pull" to today.plusDays(1)))

        val push =
            checkNotNull(
                pair.first.applyScheduleIntent(
                    "strength",
                    ScheduleIntent.Push(pushOccurrence, ScheduleScope.SESSION),
                ),
            )
        assertThat(completeQueuedWrite(push.completion)).isTrue()
        awaitPairDates(pair, listOf("Push" to today.plusDays(1), "Pull" to today.plusDays(2)))

        val skip =
            checkNotNull(
                pair.first.applyScheduleIntent(
                    "strength",
                    ScheduleIntent.Skip(pullOccurrence, ScheduleScope.SESSION),
                ),
            )
        assertThat(skip.prompt.id == push.prompt.id).isFalse()
        viewModels.awaitTrue {
            pair.first.uiState.value.undoPrompt == skip.prompt && pair.second.uiState.value.undoPrompt == skip.prompt
        }
        assertThat(pair.first.uiState.value.undoPrompt).isEqualTo(skip.prompt)
        assertThat(pair.second.uiState.value.undoPrompt).isEqualTo(skip.prompt)
        assertThat(completeQueuedWrite(skip.completion)).isTrue()
        val skippedDecisionId =
            runBlocking {
                data.database
                    .scheduleDecisionDao()
                    .observeForRun(pair.runId)
                    .first()
                    .single { it.kind == "skip_session" }
                    .id
            }

        val undoCompletion = checkNotNull(pair.actions.undo(skip.prompt.id))
        assertThat(completeQueuedWrite(undoCompletion)).isTrue()
        awaitPairDates(pair, listOf("Push" to today.plusDays(1), "Pull" to today.plusDays(2)))

        val decisions =
            runBlocking {
                data.database
                    .scheduleDecisionDao()
                    .observeForRun(pair.runId)
                    .first()
            }
        assertThat(decisions.map { it.kind }).isEqualTo(listOf("move_session"))
        assertScheduleDecisionTombstoned(skippedDecisionId)
    }

    @Test
    fun undoingPickUpRestoresMissesAndEveryLaterSessionToItsOriginalDate() {
        val today = LocalDate.now(data.clock)
        val startDay = today.minusDays(3)
        val pair = createCalendarPair(today, startDay = startDay, includeLegs = true, performedPush = true)
        val originalDates = listOf("Push" to startDay, "Pull" to today.minusDays(2), "Legs" to today.minusDays(1))
        viewModels.awaitTrue { sessionRows(pair.first).isNotEmpty() }
        assertThat(sessionRows(pair.first).map { it.sessionName to it.date }).isEqualTo(originalDates)
        viewModels.awaitTrue { sessionRows(pair.second).isNotEmpty() }
        assertThat(sessionRows(pair.second).map { it.sessionName to it.date }).isEqualTo(originalDates)

        val receipt = checkNotNull(pair.first.applyScheduleIntent("strength", ScheduleIntent.PickUpTheSlack))

        assertThat(receipt.prompt.shownText()).isEqualTo("Applied: Picked up the slack")
        awaitPairDates(pair, listOf("Push" to startDay, "Pull" to today, "Legs" to today.plusDays(1)))
        assertThat(completeQueuedWrite(receipt.completion)).isTrue()
        val decisionIds = liveDecisionIds(pair.runId)
        assertThat(decisionIds.size).isEqualTo(1)

        val undoCompletion = checkNotNull(pair.actions.undo(receipt.prompt.id))
        awaitPairDates(pair, originalDates)
        assertThat(
            sessionRows(pair.first)
                .filter { it.sessionName == "Pull" || it.sessionName == "Legs" }
                .map { it.status },
        ).isEqualTo(listOf(SessionStatus.MISSED, SessionStatus.MISSED))
        assertThat(completeQueuedWrite(undoCompletion)).isTrue()
        decisionIds.forEach(::assertScheduleDecisionTombstoned)
    }

    @Test
    fun skippingMissedPromptResolvesItsSessionsAndShowsUndo() {
        val today = LocalDate.now(data.clock)
        val startDay = today.minusDays(3)
        // Core is still to do, so skipping the missed sessions does not complete the program and hide its rows.
        val pair =
            createCalendarPair(
                today,
                startDay = startDay,
                includeLegs = true,
                includeCore = true,
                performedPush = true,
            )
        viewModels.awaitTrue {
            pair.first.uiState.value.missedPrompts
                .singleOrNull()
                ?.missedCount == 2
        }

        val receipt = checkNotNull(pair.first.applyScheduleIntent("strength", ScheduleIntent.SkipPendingMissed))

        viewModels.awaitTrue {
            pair.first.uiState.value.missedPrompts
                .isEmpty() &&
                pair.first.uiState.value.undoPrompt == receipt.prompt &&
                pair.second.uiState.value.missedPrompts
                    .isEmpty() &&
                pair.second.uiState.value.undoPrompt == receipt.prompt
        }
        assertThat(completeQueuedWrite(receipt.completion)).isTrue()
        assertThat(
            sessionRows(pair.first)
                .filter { it.sessionName == "Pull" || it.sessionName == "Legs" }
                .map { it.status },
        ).isEqualTo(listOf(SessionStatus.SKIPPED, SessionStatus.SKIPPED))
    }

    @Test
    fun pickUpRecoveryWarningAppearsInUndoSubjectAndOnTheAffectedSession() {
        data.seed()
        data.addChestExercise("press", "Chest Press")
        data.update(
            checkNotNull(data.row(MasterDataFixture.defaultId("chest")))
                .copy(recoverySeconds = 48.0 * 60 * 60),
        )
        val today = LocalDate.now(data.clock)
        val startDay = today.minusDays(3)
        val pair =
            createCalendarPair(
                today,
                withRecovery = true,
                startDay = startDay,
                includeLegs = true,
                performedPush = true,
            )
        awaitPairDates(pair, listOf("Push" to startDay, "Pull" to today.minusDays(2), "Legs" to today.minusDays(1)))

        val receipt = checkNotNull(pair.first.applyScheduleIntent("strength", ScheduleIntent.PickUpTheSlack))

        assertThat(completeQueuedWrite(receipt.completion)).isTrue()
        viewModels.awaitTrue {
            writeScheduler.advanceUntilIdle()
            pair.actions.undoPrompt.value
                ?.shownText() == "Applied: Picked up the slack · Chest 24 h/48 h" &&
                sessionRows(pair.first).singleOrNull { it.sessionName == "Pull" }?.recoveryWarning?.elapsedHours == 24
        }
        assertThat(
            pair.actions.undoPrompt.value
                ?.shownText(),
        ).isEqualTo("Applied: Picked up the slack · Chest 24 h/48 h")
        assertThat(
            sessionRows(pair.first)
                .single { it.sessionName == "Pull" }
                .recoveryWarning
                ?.elapsedHours,
        ).isEqualTo(24)
    }

    @Test
    fun pushRecoveryWarningAppearsInUndoSubjectAndOnTheAffectedSession() {
        data.seed()
        data.addChestExercise("press", "Chest Press")
        data.update(
            checkNotNull(data.row(MasterDataFixture.defaultId("chest")))
                .copy(recoverySeconds = 48.0 * 60 * 60),
        )
        val today = LocalDate.now(data.clock)
        val pair = createCalendarPair(today, withRecovery = true)
        awaitPairDates(pair, listOf("Push" to today, "Pull" to today.plusDays(1)))

        val receipt =
            checkNotNull(
                pair.first.applyScheduleIntent(
                    "strength",
                    ScheduleIntent.Push(
                        OccurrenceKey(pair.runId, SlotKey("base", 0, "day"), "push"),
                        ScheduleScope.SESSION,
                    ),
                ),
            )

        assertThat(completeQueuedWrite(receipt.completion)).isTrue()
        viewModels.awaitTrue {
            writeScheduler.advanceUntilIdle()
            pair.actions.undoPrompt.value
                ?.shownText() == "Applied: Pushed · Chest 24 h/48 h" &&
                pair.second.uiState.value.undoPrompt
                    ?.shownText() == "Applied: Pushed · Chest 24 h/48 h" &&
                sessionRows(pair.first).singleOrNull { it.sessionName == "Push" }?.recoveryWarning?.elapsedHours == 24
        }
        assertThat(
            pair.actions.undoPrompt.value
                ?.shownText(),
        ).isEqualTo("Applied: Pushed · Chest 24 h/48 h")
        assertThat(
            pair.first.uiState.value.agenda
                .filterIsInstance<CalendarAgendaRow.Day>()
                .flatMap { it.sessions }
                .single { it.sessionName == "Push" }
                .recoveryWarning
                ?.elapsedHours,
        ).isEqualTo(24)
        assertThat(
            pair.second.uiState.value.undoPrompt
                ?.shownText(),
        ).isEqualTo("Applied: Pushed · Chest 24 h/48 h")
    }

    @Test
    fun startAheadRecoveryWarningAppearsOnMovedSessionAndInUndoSubject() {
        data.seed()
        data.addChestExercise("press", "Chest Press")
        data.update(
            checkNotNull(data.row(MasterDataFixture.defaultId("chest")))
                .copy(recoverySeconds = 48.0 * 60 * 60),
        )
        runBlocking {
            data.preferences.setRecoveryMode(RecoveryMode.WARN)
            data.awaitWrites()
        }
        val today = LocalDate.now(data.clock)
        val pair = createCalendarPair(today, withRecovery = true, includeLegs = true)
        awaitPairDates(
            pair,
            listOf("Push" to today, "Pull" to today.plusDays(1), "Legs" to today.plusDays(2)),
        )

        val receipt =
            checkNotNull(
                pair.first.applyScheduleIntent(
                    "strength",
                    ScheduleIntent.StartAhead(
                        OccurrenceKey(pair.runId, SlotKey("base", 0, "day-3"), "legs"),
                        StartAheadChoice.MOVE_SKIPPED_OVER,
                    ),
                ),
            )

        assertThat(completeQueuedWrite(receipt.completion)).isTrue()
        viewModels.awaitTrue {
            writeScheduler.advanceUntilIdle()
            pair.actions.undoPrompt.value
                ?.shownText() == "Applied: Started early · Chest 24 h/48 h" &&
                sessionRows(pair.first).singleOrNull { it.sessionName == "Push" }?.recoveryWarning?.elapsedHours == 24
        }

        assertThat(
            pair.actions.undoPrompt.value
                ?.shownText(),
        ).isEqualTo("Applied: Started early · Chest 24 h/48 h")
        assertThat(
            sessionRows(pair.first)
                .single { it.sessionName == "Push" }
                .recoveryWarning
                ?.elapsedHours,
        ).isEqualTo(24)
    }

    private data class CalendarPair(
        val runId: String,
        val first: CalendarViewModel,
        val second: CalendarViewModel,
        val actions: ScheduleActions,
    )

    private fun createCalendarPair(
        today: LocalDate,
        withRecovery: Boolean = false,
        startDay: LocalDate = today,
        includeLegs: Boolean = false,
        performedPush: Boolean = false,
        includeCore: Boolean = false,
    ): CalendarPair {
        insertActiveTwoSessionProgram(today, withRecovery, startDay, includeLegs, includeCore)
        val runId =
            runBlocking {
                data.database
                    .programRunDao()
                    .findLiveForProgram("strength")
                    .single()
                    .id
            }
        val workoutLogging = workoutLogging(runId, startDay, performedPush)
        val ticker =
            DayTicker(
                ApplicationProvider.getApplicationContext(),
                data.clock,
                Dispatchers.Default,
                ScheduleZoneProvider { ZoneOffset.UTC },
                ScheduleResumeEvents { {} },
            )
        val repository =
            ScheduleRepository(
                database = data.database,
                programs = data.programRepository,
                ticker = ticker,
                workoutLogging = workoutLogging,
                dispatcher = Dispatchers.Default,
                calculateProjection =
                    { skeleton, run, date, horizon, zone, decisions, performed ->
                        ScheduleProjector.project(skeleton, run, date, horizon, zone, decisions, performed)
                    },
                sharingScope = sharing.create(),
            )
        val recoveryAdapter = createRecoveryAdapter(withRecovery, workoutLogging)
        val actions =
            ScheduleActions(
                repository,
                ScheduleWriter(data.database, LocalUserWriteQueue(writeScope), data.clock, data.planWriter),
                data.clock,
                data.ids,
                writeScope,
                recoveryAdapter,
            )
        val first = createCalendarViewModel(repository, actions, "calendar-first", recoveryAdapter, workoutLogging)
        val second = createCalendarViewModel(repository, actions, "calendar-second", recoveryAdapter, workoutLogging)
        return CalendarPair(runId, first, second, actions)
    }

    private fun workoutLogging(
        runId: String,
        startDay: LocalDate,
        performedPush: Boolean,
    ): WorkoutLoggingBridge =
        if (performedPush) {
            FakeWorkoutLoggingBridge(
                listOf(
                    Performed(
                        occurrence = OccurrenceKey(runId, SlotKey("base", 0, "day"), "push"),
                        programId = "strength",
                        logId = "push-performed",
                        startedAt = startDay.atTime(8, 0).atOffset(ZoneOffset.UTC).toInstant(),
                        zoneId = ZoneOffset.UTC.id,
                        state = PerformedState.COMPLETED,
                        displayName = "Push",
                        programName = "Strength",
                    ),
                ),
            )
        } else {
            NoWorkoutLogging()
        }

    private fun createRecoveryAdapter(
        enabled: Boolean,
        workoutLogging: WorkoutLoggingBridge,
    ): ScheduleRecoveryAdapter? =
        if (enabled) {
            ScheduleRecoveryAdapter(
                data.programRepository,
                data.recoveryInputsReader,
                workoutLogging,
                Dispatchers.Default,
                RecoveryExecutionCheck::check,
            )
        } else {
            null
        }

    private fun createCalendarViewModel(
        repository: ScheduleRepository,
        actions: ScheduleActions,
        key: String,
        recoveryAdapter: ScheduleRecoveryAdapter? = null,
        workoutLogging: WorkoutLoggingBridge,
    ): CalendarViewModel =
        viewModels
            .register(
                key,
                CalendarViewModel(
                    repository,
                    memoryDevicePreferences(),
                    Dispatchers.Default,
                    workoutLogging,
                    actions,
                    recoveryAdapter,
                    clock = Clock.systemUTC(),
                ),
            ).also { it.uiState.onEach { }.launchIn(it.viewModelScope) }

    private fun assertOptimisticPush(
        pair: CalendarPair,
        today: LocalDate,
        receipt: dk.rohden.denz.schedule.ui.ScheduleActionReceipt,
    ) {
        awaitPairDates(pair, listOf("Push" to today.plusDays(1), "Pull" to today.plusDays(2)))
        assertThat(receipt.completion.isCompleted).isFalse()
        assertThat(
            runBlocking { data.database.scheduleDecisionDao().findLiveForProgram("strength") },
        ).isEqualTo(emptyList())
        assertThat(pair.second.uiState.value.undoPrompt).isEqualTo(receipt.prompt)
    }

    private fun assertUndoOverlay(
        pair: CalendarPair,
        today: LocalDate,
    ) {
        awaitPairDates(pair, listOf("Push" to today, "Pull" to today.plusDays(1)))
        assertThat(pair.first.uiState.value.undoPrompt).isEqualTo(null)
        assertThat(pair.second.uiState.value.undoPrompt).isEqualTo(null)
    }

    private fun completeQueuedWrite(completion: Deferred<Boolean>): Boolean {
        viewModels.awaitTrue {
            writeScheduler.advanceUntilIdle()
            completion.isCompleted
        }
        return runBlocking { completion.await() }
    }

    private fun awaitPairDates(
        pair: CalendarPair,
        expected: List<Pair<String, LocalDate>>,
    ) {
        viewModels.awaitTrue { hasDates(pair.first, expected) }
        viewModels.awaitTrue { hasDates(pair.second, expected) }
    }

    private fun liveDecisionIds(runId: String): List<String> =
        runBlocking {
            data.database
                .scheduleDecisionDao()
                .observeForRun(runId)
                .first()
                .map { it.id }
        }

    private fun assertScheduleDecisionTombstoned(decisionId: String) {
        val storedDecision =
            runBlocking {
                data.database
                    .scheduleDecisionDao()
                    .findByIdIncludingDeleted(decisionId)
            }
        assertThat(storedDecision?.deletedAt).isNotNull()
    }

    private fun hasDates(
        viewModel: CalendarViewModel,
        expected: List<Pair<String, LocalDate>>,
    ): Boolean =
        sessionRows(viewModel)
            .map { it.sessionName to it.date } == expected

    private fun sessionRows(viewModel: CalendarViewModel) =
        viewModel.uiState.value.agenda
            .filterIsInstance<CalendarAgendaRow.Day>()
            .flatMap { day -> day.sessions }

    private fun insertActiveTwoSessionProgram(
        today: LocalDate,
        withRecovery: Boolean = false,
        startDay: LocalDate = today,
        includeLegs: Boolean = false,
        includeCore: Boolean = false,
    ) {
        val planCreatedAt = startDay.atStartOfDay(ZoneOffset.UTC).toInstant()
        data.insert(programRow("strength", "Strength"))
        data.insertPhases(phaseRow("base", "strength", name = "Base"))
        data.insertDays(dayRow("day", "strength", "base").copy(createdAt = planCreatedAt))
        data.insertSessions(sessionRow("push", "strength", "day", name = "Push"))
        data.insertDays(dayRow("day-2", "strength", "base", position = 1).copy(createdAt = planCreatedAt))
        data.insertSessions(sessionRow("pull", "strength", "day-2", name = "Pull"))
        if (includeLegs) {
            data.insertDays(dayRow("day-3", "strength", "base", position = 2).copy(createdAt = planCreatedAt))
            data.insertSessions(sessionRow("legs", "strength", "day-3", name = "Legs"))
        }
        if (includeCore) {
            data.insertDays(dayRow("day-4", "strength", "base", position = 3).copy(createdAt = planCreatedAt))
            data.insertSessions(sessionRow("core", "strength", "day-4", name = "Core"))
        }
        if (withRecovery) {
            val blocks =
                buildList {
                    add(blockRow("push-block", "strength", "push", "press"))
                    add(blockRow("pull-block", "strength", "pull", "press"))
                    if (includeLegs) add(blockRow("legs-block", "strength", "legs", "press"))
                }
            data.insertBlocks(*blocks.toTypedArray())
        }
        assertThat(runBlocking { data.planWriter.start("strength", today).await() }).isTrue()
        if (startDay != today) {
            runBlocking {
                val run =
                    data.database
                        .programRunDao()
                        .findLiveForProgram("strength")
                        .single()
                data.database.programRunDao().update(
                    run.copy(startDay = startDay.toEpochDay(), startDayChangedAt = data.clock.instant()),
                )
            }
        }
    }
}
