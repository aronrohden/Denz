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
import dk.rohden.denz.data.schedule.ScheduleRepository
import dk.rohden.denz.data.schedule.ScheduleResumeEvents
import dk.rohden.denz.data.schedule.ScheduleWriter
import dk.rohden.denz.data.schedule.ScheduleZoneProvider
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.ScheduleIntent
import dk.rohden.denz.domain.schedule.ScheduleProjector
import dk.rohden.denz.domain.schedule.ScheduleScope
import dk.rohden.denz.domain.schedule.SlotKey
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.memoryDevicePreferences
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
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
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class ScheduleActionsViewModelTest {
    private val data = MasterDataFixture()
    private val viewModels = ViewModelHarness(data)
    private val writeScheduler = TestCoroutineScheduler()
    private val writeScope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(writeScheduler))

    @After
    fun close() {
        writeScheduler.advanceUntilIdle()
        writeScope.cancel()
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
        val undoCompletion = checkNotNull(pair.actions.undo(receipt.prompt.id))
        assertUndoOverlay(pair, today)
        assertThat(completeQueuedWrite(undoCompletion)).isTrue()
        assertScheduleDecisionTombstoned(pair.runId)
    }

    private data class CalendarPair(
        val runId: String,
        val first: CalendarViewModel,
        val second: CalendarViewModel,
        val actions: ScheduleActions,
    )

    private fun createCalendarPair(today: LocalDate): CalendarPair {
        insertActiveTwoSessionProgram(today)
        val runId =
            runBlocking {
                data.database
                    .programRunDao()
                    .findLiveForProgram("strength")
                    .single()
                    .id
            }
        val ticker =
            DayTicker(
                ApplicationProvider.getApplicationContext<Context>(),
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
                workoutLogging = NoWorkoutLogging(),
                dispatcher = Dispatchers.Default,
                calculateProjection =
                    { skeleton, run, date, horizon, zone, decisions, performed ->
                        ScheduleProjector.project(skeleton, run, date, horizon, zone, decisions, performed)
                    },
            )
        val actions =
            ScheduleActions(
                repository,
                ScheduleWriter(data.database, LocalUserWriteQueue(writeScope), data.clock),
                data.clock,
                data.ids,
                writeScope,
            )
        val first = createCalendarViewModel(repository, actions, "calendar-first")
        val second = createCalendarViewModel(repository, actions, "calendar-second")
        return CalendarPair(runId, first, second, actions)
    }

    private fun createCalendarViewModel(
        repository: ScheduleRepository,
        actions: ScheduleActions,
        key: String,
    ): CalendarViewModel =
        viewModels
            .register(
                key,
                CalendarViewModel(
                    repository,
                    memoryDevicePreferences(),
                    Dispatchers.Default,
                    NoWorkoutLogging(),
                    actions,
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

    private fun assertScheduleDecisionTombstoned(runId: String) {
        val storedDecision =
            runBlocking {
                data.database
                    .scheduleDecisionDao()
                    .observeForRun(runId)
                    .first()
                    .single()
            }
        assertThat(storedDecision.deletedAt).isNotNull()
    }

    private fun hasDates(
        viewModel: CalendarViewModel,
        expected: List<Pair<String, LocalDate>>,
    ): Boolean =
        viewModel.uiState.value.agenda
            .filterIsInstance<CalendarAgendaRow.Day>()
            .flatMap { day -> day.sessions.map { it.sessionName to day.date } } == expected

    private fun insertActiveTwoSessionProgram(today: LocalDate) {
        data.insert(programRow("strength", "Strength"))
        data.insertPhases(phaseRow("base", "strength", name = "Base"))
        data.insertDays(dayRow("day", "strength", "base"))
        data.insertSessions(sessionRow("push", "strength", "day", name = "Push"))
        data.insertDays(dayRow("day-2", "strength", "base", position = 1))
        data.insertSessions(sessionRow("pull", "strength", "day-2", name = "Pull"))
        assertThat(runBlocking { data.planWriter.start("strength", today).await() }).isTrue()
    }
}
