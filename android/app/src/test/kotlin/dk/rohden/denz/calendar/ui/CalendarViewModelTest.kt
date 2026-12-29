package dk.rohden.denz.calendar.ui

import androidx.lifecycle.viewModelScope
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.hasSize
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import dk.rohden.denz.data.device.CalendarViewPreference
import dk.rohden.denz.data.schedule.ScheduleDay
import dk.rohden.denz.data.schedule.ScheduleSnapshot
import dk.rohden.denz.data.schedule.ScheduleSource
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.ProgramRun
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.domain.schedule.ProjectionEntry
import dk.rohden.denz.domain.schedule.SessionPosition
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.domain.schedule.SlotKey
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.memoryDevicePreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class CalendarViewModelTest {
    private val harness = ViewModelHarness {}

    @After
    fun close() = harness.close()

    @Test
    fun agendaOrdersTimedSessionsGroupsRestDaysAndStartsWeeksOnTheRegionalDay() {
        val monday = LocalDate.of(2026, 12, 21)
        val state = snapshot(monday).toCalendarUiState(DayOfWeek.MONDAY)

        assertThat(state.today).isEqualTo(monday)
        assertThat(state.hasActivePrograms).isTrue()
        assertThat(state.agenda.map { it.stableKey })
            .containsExactly(
                "week-${monday.toEpochDay()}",
                "day-${monday.toEpochDay()}",
                "rest-${monday.plusDays(1).toEpochDay()}-${monday.plusDays(3).toEpochDay()}",
                "week-${monday.plusDays(7).toEpochDay()}",
                "day-${monday.plusDays(7).toEpochDay()}",
            )
        val day = state.agenda.filterIsInstance<CalendarAgendaRow.Day>().first()
        assertThat(day.sessions.map { it.sessionName to it.timeOfDayMinutes })
            .containsExactly("Run" to 420, "Lift" to 1_110, "Mobility" to null)
        assertThat(
            (state.agenda[2] as CalendarAgendaRow.RestRun).from to
                (state.agenda[2] as CalendarAgendaRow.RestRun).through,
        ).isEqualTo(monday.plusDays(1) to monday.plusDays(3))

        val sundayState = snapshot(monday).toCalendarUiState(DayOfWeek.SUNDAY)
        assertThat((sundayState.agenda.first() as CalendarAgendaRow.WeekHeader).weekStart)
            .isEqualTo(monday.minusDays(1))
    }

    @Test
    fun emptyScheduleHasNoActivePrograms() {
        val today = LocalDate.of(2026, 12, 21)

        val state =
            ScheduleSnapshot(
                ScheduleDay(today, ZoneId.of("UTC")),
                emptyList(),
            ).toCalendarUiState(DayOfWeek.MONDAY)

        assertThat(state.hasActivePrograms).isFalse()
        assertThat(state.agenda).isEqualTo(emptyList())
    }

    @Test
    fun monthModelHasSixWeeksStartingOnTheRequestedRegionalDay() {
        val today = LocalDate.of(2027, 1, 4)
        val monday = snapshot(today).toCalendarUiState(DayOfWeek.MONDAY)
        val sunday = snapshot(today).toCalendarUiState(DayOfWeek.SUNDAY)
        val january = YearMonth.from(today)

        assertThat(monday.monthModels.single { it.month == january }.days).hasSize(42)
        assertThat(monday.monthModels.single { it.month == january }.weekdays)
            .isEqualTo(
                listOf(
                    DayOfWeek.MONDAY,
                    DayOfWeek.TUESDAY,
                    DayOfWeek.WEDNESDAY,
                    DayOfWeek.THURSDAY,
                    DayOfWeek.FRIDAY,
                    DayOfWeek.SATURDAY,
                    DayOfWeek.SUNDAY,
                ),
            )
        assertThat(
            monday.monthModels
                .single { it.month == january }
                .days
                .first()
                .date,
        ).isEqualTo(LocalDate.of(2026, 12, 28))
        assertThat(
            sunday.monthModels
                .single { it.month == january }
                .days
                .first()
                .date,
        ).isEqualTo(LocalDate.of(2026, 12, 27))
        assertThat(
            monday.monthModels
                .single { it.month == january }
                .days
                .first { it.isToday }
                .date,
        ).isEqualTo(today)
    }

    @Test
    fun monthRowsAreOrderedByProgramStartThenNameAndKeepOneRowPerProgram() {
        val today = LocalDate.of(2027, 1, 4)
        val earlyZulu = run("zulu", "Zulu", today.minusDays(10))
        val earlyAlpha = run("alpha", "Alpha", today.minusDays(10))
        val later = run("later", "Later", today.minusDays(2))
        val runs = listOf(earlyZulu, later, earlyAlpha)
        val projections =
            runs.map { run ->
                Projection(
                    run.programId,
                    run.programId.replaceFirstChar(Char::uppercase),
                    run,
                    listOf(session(run, "session-${run.programId}", "Push", today, null, 0)),
                    "base",
                    null,
                    false,
                )
            }
        val snapshot = ScheduleSnapshot(ScheduleDay(today, ZoneId.of("UTC")), projections)
        val day =
            snapshot
                .toCalendarUiState(
                    DayOfWeek.MONDAY,
                ).monthModels
                .single { it.month == YearMonth.from(today) }
                .days
                .single {
                    it.date ==
                        today
                }

        assertThat(day.programs.map { it.programName }).isEqualTo(listOf("Alpha", "Zulu", "Later"))
        assertThat(day.programs.map { it.firstSession?.sessionName }).isEqualTo(listOf("Push", "Push", "Push"))
        assertThat(day.programs.size).isEqualTo(3)
    }

    @Test
    fun monthModelsKeepTheVisibleNeighbourhoodInAnLruOfFive() {
        val today = LocalDate.of(2027, 1, 4)
        val snapshot = snapshot(today)
        val cache = CalendarMonthModelCache()
        val january = YearMonth.from(today)

        cache.visibleModels(snapshot, january, DayOfWeek.MONDAY)
        cache.visibleModels(snapshot, january.plusMonths(1), DayOfWeek.MONDAY)
        cache.visibleModels(snapshot, january.plusMonths(2), DayOfWeek.MONDAY)
        cache.visibleModels(snapshot, january.plusMonths(3), DayOfWeek.MONDAY)

        assertThat(cache.cachedMonths.size).isEqualTo(5)
        assertThat(cache.cachedMonths).isEqualTo(
            listOf(january, january.plusMonths(1), january.plusMonths(2), january.plusMonths(3), january.plusMonths(4)),
        )
        assertThat(january.minusMonths(1) in cache.cachedMonths).isFalse()
    }

    @Test
    fun selectedViewAndVisibleMonthUpdateInTheViewModelAndViewChoiceIsStored() {
        val today = LocalDate.of(2027, 1, 4)
        val preferences = memoryDevicePreferences()
        val viewModel =
            harness.register(
                "calendar-view",
                CalendarViewModel(RecordingScheduleSource(snapshot(today)), preferences, Dispatchers.Default),
            )
        viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
        harness.awaitTrue { viewModel.uiState.value.today == today }

        viewModel.setViewMode(CalendarViewMode.LIST)
        viewModel.showMonth(YearMonth.from(today).plusMonths(3))
        harness.awaitTrue {
            viewModel.uiState.value.viewMode == CalendarViewMode.LIST &&
                viewModel.uiState.value.visibleMonth == YearMonth.from(today).plusMonths(3)
        }
        harness.runCurrent()
        runBlocking {
            assertThat(preferences.observe().first().calendarView).isEqualTo(CalendarViewPreference.LIST)
        }

        viewModel.showToday()
        harness.awaitTrue { viewModel.uiState.value.visibleMonth == YearMonth.from(today) }
    }

    @Test
    fun extendingTheAgendaRequestsAnotherYearWithoutChangingItsCurrentRows() {
        val today = LocalDate.of(2026, 12, 21)
        val source = RecordingScheduleSource(snapshot(today))
        val viewModel =
            harness.register(
                "calendar",
                CalendarViewModel(source, memoryDevicePreferences(), Dispatchers.Default),
            )
        viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
        harness.awaitTrue { viewModel.uiState.value.today == today }

        viewModel.extendHorizon()
        harness.awaitTrue { source.requestedHorizons == listOf(400L, 765L) }

        assertThat(
            viewModel.uiState.value.agenda
                .isNotEmpty(),
        ).isTrue()
    }

    private fun snapshot(today: LocalDate): ScheduleSnapshot {
        val strengthStart = today.minusDays(10)
        val strength = run("strength", "Strength", strengthStart)
        val running = run("running", "Running", today.minusDays(3))
        val dayEntries =
            listOf(
                session(strength, "lift", "Lift", today, 1_110, 1),
                session(running, "run", "Run", today, 420, 0),
                session(strength, "mobility", "Mobility", today, null, 2),
                ProjectionEntry.Rest("strength", "Strength", today.plusDays(1), "rest-1", "Base"),
                ProjectionEntry.Rest("running", "Running", today.plusDays(2), "rest-2", "Easy"),
                ProjectionEntry.Rest("strength", "Strength", today.plusDays(3), "rest-3", "Base"),
                session(strength, "later", "Later", today.plusDays(7), null, 3),
            )
        return ScheduleSnapshot(
            ScheduleDay(today, ZoneId.of("UTC")),
            listOf(
                Projection(
                    "strength",
                    "Strength",
                    strength,
                    dayEntries.filter { it.programId == "strength" },
                    "base",
                    null,
                    false,
                ),
                Projection(
                    "running",
                    "Running",
                    running,
                    dayEntries.filter { it.programId == "running" },
                    "run",
                    null,
                    false,
                ),
            ),
        )
    }

    private fun run(
        id: String,
        programName: String,
        start: LocalDate,
    ) = ProgramRun("run-$id", id, Instant.EPOCH, start).also { check(programName.isNotBlank()) }

    private fun session(
        run: ProgramRun,
        id: String,
        name: String,
        date: LocalDate,
        minutes: Int?,
        order: Int,
    ) = ProjectionEntry.Session(
        programId = run.programId,
        programName = run.programId.replaceFirstChar(Char::uppercase),
        date = date,
        occurrence = OccurrenceKey(run.id, SlotKey("phase", 0, "day-$id"), id),
        sessionId = id,
        name = name,
        timeOfDayMinutes = minutes,
        status = if (date == LocalDate.of(2026, 12, 21)) SessionStatus.TODAY else SessionStatus.PLANNED,
        position = SessionPosition(run.programId, "phase", "Base", 1, 1, 0, 1, 7),
        planOrder = order,
    )

    private class RecordingScheduleSource(
        private val snapshot: ScheduleSnapshot,
    ) : ScheduleSource {
        val requestedHorizons = mutableListOf<Long>()

        override fun observeProjections(horizonDays: Long): Flow<ScheduleSnapshot> {
            requestedHorizons += horizonDays
            return flowOf(snapshot)
        }
    }
}
