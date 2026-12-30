package dk.rohden.denz.calendar.ui

import androidx.lifecycle.viewModelScope
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.hasSize
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isGreaterThan
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.device.CalendarViewPreference
import dk.rohden.denz.data.schedule.DEFAULT_SCHEDULE_HORIZON_DAYS
import dk.rohden.denz.data.schedule.ScheduleDay
import dk.rohden.denz.data.schedule.ScheduleSnapshot
import dk.rohden.denz.data.schedule.ScheduleSource
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.Performed
import dk.rohden.denz.domain.schedule.PerformedState
import dk.rohden.denz.domain.schedule.ProgramRun
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.domain.schedule.ProjectionEntry
import dk.rohden.denz.domain.schedule.SchedulePhase
import dk.rohden.denz.domain.schedule.ScheduleProjector
import dk.rohden.denz.domain.schedule.ScheduleScope
import dk.rohden.denz.domain.schedule.ScheduleSession
import dk.rohden.denz.domain.schedule.ScheduleSkeleton
import dk.rohden.denz.domain.schedule.SessionPosition
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.domain.schedule.SlotKey
import dk.rohden.denz.schedule.ui.ScheduleStatus
import dk.rohden.denz.testing.FakeWorkoutLoggingBridge
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.memoryDevicePreferences
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.concurrent.CopyOnWriteArrayList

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
                "rest-${monday.plusDays(1).toEpochDay()}-${monday.plusDays(6).toEpochDay()}",
                "week-${monday.plusDays(7).toEpochDay()}",
                "day-${monday.plusDays(7).toEpochDay()}",
            )
        val day = state.agenda.filterIsInstance<CalendarAgendaRow.Day>().first()
        assertThat(day.sessions.map { it.sessionName to it.timeOfDayMinutes })
            .containsExactly("Run" to 420, "Lift" to 1_110, "Mobility" to null)
        assertThat(
            (state.agenda[2] as CalendarAgendaRow.RestRun).from to
                (state.agenda[2] as CalendarAgendaRow.RestRun).through,
        ).isEqualTo(monday.plusDays(1) to monday.plusDays(6))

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
    fun missedPromptsArePerProgramAndPushIsOfferedOnlyForTheEarliestMissedDayYesterday() {
        val today = LocalDate.of(2027, 1, 4)
        val strength = run("strength", "Strength", today.minusDays(5))
        val sharedSlot = SlotKey("base", 0, "yesterday")
        val yesterdayPush =
            session(strength, "push", "Push", today.minusDays(1), null, 0)
                .copy(
                    occurrence = OccurrenceKey(strength.id, sharedSlot, "push"),
                    status = SessionStatus.MISSED,
                )
        val yesterdayPull =
            session(strength, "pull", "Pull", today.minusDays(1), null, 1)
                .copy(
                    occurrence = OccurrenceKey(strength.id, sharedSlot, "pull"),
                    status = SessionStatus.MISSED,
                )
        val running = run("running", "Running", today.minusDays(5))
        val olderMiss = session(running, "run", "Run", today.minusDays(2), null, 0).copy(status = SessionStatus.MISSED)
        val snapshot =
            ScheduleSnapshot(
                ScheduleDay(today, ZoneId.of("UTC")),
                listOf(
                    Projection(
                        strength.programId,
                        "Strength",
                        strength,
                        listOf(yesterdayPush, yesterdayPull),
                        "base",
                        null,
                        false,
                    ),
                    Projection(running.programId, "Running", running, listOf(olderMiss), "base", null, false),
                ),
            )

        val prompts = snapshot.toCalendarUiState(DayOfWeek.MONDAY).missedPrompts

        assertThat(prompts.map { it.programName }).containsExactly("Running", "Strength")
        val strengthPrompt = prompts.single { it.programId == "strength" }
        assertThat(strengthPrompt.missedCount).isEqualTo(2)
        assertThat(strengthPrompt.earliestDate).isEqualTo(today.minusDays(1))
        assertThat(strengthPrompt.pushOccurrence).isEqualTo(yesterdayPush.occurrence)
        assertThat(strengthPrompt.pushScopes).containsExactly(ScheduleScope.SESSION, ScheduleScope.DAY)
        val runningPrompt = prompts.single { it.programId == "running" }
        assertThat(runningPrompt.missedCount).isEqualTo(1)
        assertThat(runningPrompt.pushOccurrence).isEqualTo(null)
        assertThat(runningPrompt.pushScopes).isEqualTo(emptyList())
    }

    @Test
    fun monthModelHasSixWeeksStartingOnTheRequestedRegionalDay() {
        val today = LocalDate.of(2027, 1, 4)
        val monday = snapshot(today).toCalendarUiState(DayOfWeek.MONDAY)
        val sunday = snapshot(today).toCalendarUiState(DayOfWeek.SUNDAY)
        val january = YearMonth.from(today)

        assertThat(monday.monthModels.map { it.month })
            .containsExactly(january.minusMonths(1), january, january.plusMonths(1))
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
    fun daysBeforeARunStartsAndAfterItEndsShowNothingWhileDaysInsideItStayRest() {
        val today = LocalDate.of(2027, 1, 6)
        val firstDay = today.plusDays(5)
        val lastDay = firstDay.plusDays(3)
        val strength = run("strength", "Strength", firstDay)
        val projection =
            Projection(
                strength.programId,
                "Strength",
                strength,
                listOf(
                    session(strength, "push", "Push", firstDay, null, 0),
                    ProjectionEntry.Rest("strength", "Strength", firstDay.plusDays(1), "rest", "Base"),
                    ProjectionEntry.Rest("strength", "Strength", lastDay, "gap", "Base"),
                ),
                "base",
                lastDay,
                false,
            )

        val state =
            ScheduleSnapshot(ScheduleDay(today, ZoneId.of("UTC")), listOf(projection))
                .toCalendarUiState(DayOfWeek.MONDAY)
        val days = state.monthModels.single { it.month == YearMonth.from(today) }.days

        assertThat(days.filter { it.programs.isNotEmpty() }.map { it.date })
            .isEqualTo((0L..3L).map(firstDay::plusDays))
        assertThat(days.flatMap { it.programs }.map { it.status })
            .containsExactly(ScheduleStatus.PLANNED, ScheduleStatus.REST, ScheduleStatus.REST, ScheduleStatus.REST)
        assertThat(state.agenda.map { it.stableKey })
            .containsExactly(
                "week-${firstDay.toEpochDay()}",
                "day-${firstDay.toEpochDay()}",
                "rest-${firstDay.plusDays(1).toEpochDay()}-${lastDay.toEpochDay()}",
            )
    }

    @Test
    fun performedRecordsOutsideCurrentRunsLoadHistoryIntoTheirProgramOrTheOtherRow() {
        val today = LocalDate.of(2027, 1, 4)
        val currentRun = run("strength", "Strength", today.minusDays(2))
        val currentProjection =
            Projection(
                currentRun.programId,
                "Strength",
                currentRun,
                listOf(session(currentRun, "today", "Today", today, null, 0).copy(status = SessionStatus.TODAY)),
                "base",
                null,
                false,
            )
        val oldStrengthRecord =
            performed("strength", "run-before-restart", "log-old", "Old Push", today.minusDays(34))
        val completedProgramRecord =
            performed("completed", "run-completed", "log-completed", "Finished Pull", today.minusDays(32))
        val source =
            RecordingScheduleSource(ScheduleSnapshot(ScheduleDay(today, ZoneId.of("UTC")), listOf(currentProjection)))
        val bridge = FakeWorkoutLoggingBridge(listOf(oldStrengthRecord, completedProgramRecord))
        val viewModel =
            harness.register(
                "calendar-history",
                CalendarViewModel(
                    source,
                    memoryDevicePreferences(),
                    Dispatchers.Default,
                    bridge,
                    clock = Clock.systemUTC(),
                ),
            )
        viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
        harness.awaitTrue { viewModel.uiState.value.hasPerformedSessions }

        val state = viewModel.uiState.value
        val oldStrength = monthDay(state, today.minusDays(34))
        val completed = monthDay(state, today.minusDays(32))

        assertThat(oldStrength.programs.map { it.programName }).containsExactly("Strength")
        val oldSession = oldStrength.programs.single().firstSession
        assertThat(oldSession?.sessionName).isEqualTo("Old Push")
        assertThat(oldSession?.logId).isEqualTo("log-old")
        assertThat(oldSession?.status).isEqualTo(SessionStatus.DONE)
        val otherRow = completed.programs.single { it.isOther }
        assertThat(otherRow.programName).isNull()
        assertThat(otherRow.firstSession?.sessionName).isEqualTo("Finished Pull")
        assertThat(otherRow.firstSession?.status).isEqualTo(SessionStatus.DONE)
        assertThat(state.agenda.filterIsInstance<CalendarAgendaRow.Day>().map { it.date })
            .containsExactly(today.minusDays(34), today.minusDays(32), today)
        assertRestartedRunIsStillToday(state, today)
    }

    private fun assertRestartedRunIsStillToday(
        state: CalendarUiState,
        today: LocalDate,
    ) {
        val restartedRunToday =
            state.agenda
                .filterIsInstance<CalendarAgendaRow.Day>()
                .single { it.date == today }
                .sessions
                .single()
        assertThat(restartedRunToday.sessionName).isEqualTo("Today")
        assertThat(restartedRunToday.status).isEqualTo(SessionStatus.TODAY)
    }

    @Test
    fun agendaIncludesHistoryBackToTheEarliestPerformedRecordAndCurrentRunStart() {
        val today = LocalDate.of(2027, 1, 4)
        val runStart = today.minusDays(10)
        val earliestPerformedDate = today.minusDays(34)
        val fixture = historyFixture(today, runStart, earliestPerformedDate)
        val viewModel =
            harness.register(
                "calendar-earliest-history",
                CalendarViewModel(
                    RecordingScheduleSource(fixture.snapshot),
                    memoryDevicePreferences(),
                    Dispatchers.Default,
                    FakeWorkoutLoggingBridge(fixture.performed),
                    clock = Clock.systemUTC(),
                ),
            )
        viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
        harness.awaitTrue {
            viewModel.uiState.value.agenda
                .filterIsInstance<CalendarAgendaRow.Day>()
                .any { it.date == earliestPerformedDate }
        }

        val days =
            viewModel.uiState.value.agenda
                .filterIsInstance<CalendarAgendaRow.Day>()
        assertThat(days.map { it.date }).containsExactly(earliestPerformedDate, runStart, today)
        assertThat(
            days
                .first()
                .sessions
                .single()
                .sessionName,
        ).isEqualTo("Earlier Push")
        assertThat(days[1].sessions.single().status).isEqualTo(SessionStatus.DONE)
        assertThat(
            days
                .last()
                .sessions
                .single()
                .sessionName,
        ).isEqualTo("Today")
    }

    private data class CalendarHistoryFixture(
        val snapshot: ScheduleSnapshot,
        val performed: List<Performed>,
    )

    private fun historyFixture(
        today: LocalDate,
        runStart: LocalDate,
        earliestPerformedDate: LocalDate,
    ): CalendarHistoryFixture {
        val currentRun = run("strength", "Strength", runStart)
        val runStartSession =
            session(
                currentRun,
                "start",
                "First Push",
                runStart,
                null,
                0,
            ).copy(status = SessionStatus.DONE)
        val todaySession = session(currentRun, "today", "Today", today, null, 1).copy(status = SessionStatus.TODAY)
        val projection =
            Projection(
                currentRun.programId,
                "Strength",
                currentRun,
                listOf(runStartSession, todaySession),
                "base",
                today,
                false,
            )
        val startRecord =
            Performed(
                occurrence = runStartSession.occurrence,
                programId = currentRun.programId,
                logId = "log-run-start",
                startedAt = runStart.atTime(23, 30).atZone(ZoneId.of("Europe/Copenhagen")).toInstant(),
                zoneId = "Europe/Copenhagen",
                state = PerformedState.STARTED,
                displayName = "First Push",
                programName = "Strength",
            )
        val earlierRecord =
            performed("strength", "run-before-restart", "log-earlier", "Earlier Push", earliestPerformedDate)
        return CalendarHistoryFixture(
            ScheduleSnapshot(ScheduleDay(today, ZoneId.of("UTC")), listOf(projection)),
            listOf(startRecord, earlierRecord),
        )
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
                CalendarViewModel(
                    RecordingScheduleSource(snapshot(today)),
                    preferences,
                    Dispatchers.Default,
                    clock = Clock.systemUTC(),
                ),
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
                CalendarViewModel(source, memoryDevicePreferences(), Dispatchers.Default, clock = Clock.systemUTC()),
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

    @Test
    fun pagingPastTheHorizonCalculatesThoseMonthsAndNeverShowsUncalculatedDaysAsRest() {
        val today = LocalDate.of(2027, 1, 4)
        val source = ProjectingScheduleSource(today)
        val viewModel =
            harness.register(
                "calendar-far",
                CalendarViewModel(source, memoryDevicePreferences(), Dispatchers.Default, clock = Clock.systemUTC()),
            )
        viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
        harness.awaitTrue { viewModel.uiState.value.today == today }
        val month = YearMonth.from(today).plusMonths(20)
        val lastOfNextGrid = month.plusMonths(2).atDay(7)

        viewModel.showMonth(month)
        harness.awaitTrue {
            val state = viewModel.uiState.value
            state.visibleMonth == month &&
                state.monthModels
                    .firstOrNull { it.month == month }
                    ?.days
                    ?.all { it.sessions.isNotEmpty() } == true
        }

        assertThat(source.requestedHorizons.last())
            .isGreaterThan(ChronoUnit.DAYS.between(today, lastOfNextGrid))
        assertThat(
            viewModel.uiState.value.monthModels
                .first { it.month == month.plusMonths(1) }
                .days
                .all { it.sessions.isNotEmpty() },
        ).isTrue()
    }

    @Test
    fun aDayBeyondTheCalculatedHorizonHasNoProgramRowInsteadOfRest() {
        val today = LocalDate.of(2027, 1, 4)
        val snapshot = ProjectingScheduleSource(today).snapshot(DEFAULT_SCHEDULE_HORIZON_DAYS)
        val month = YearMonth.from(today).plusMonths(20)

        val state = snapshot.toCalendarUiState(DayOfWeek.MONDAY, requestedMonth = month)

        assertThat(
            state.monthModels
                .first { it.month == month }
                .days
                .flatMap { it.programs },
        ).isEmpty()
    }

    @Test
    fun resubscribingAfterTheStopTimeoutKeepsTheLoadedCalendar() {
        val today = LocalDate.of(2027, 1, 4)
        val later = today.plusDays(1)
        val second = CompletableDeferred<ScheduleSnapshot>()
        var collections = 0
        val stopped = CompletableDeferred<Unit>()
        val source =
            object : ScheduleSource {
                override fun observeProjections(horizonDays: Long): Flow<ScheduleSnapshot> =
                    flow {
                        emit(if (collections++ == 0) snapshot(today) else second.await())
                        try {
                            awaitCancellation()
                        } finally {
                            stopped.complete(Unit)
                        }
                    }
            }
        val viewModel =
            harness.register(
                "calendar-resubscribe",
                CalendarViewModel(source, memoryDevicePreferences(), Dispatchers.Default, clock = Clock.systemUTC()),
            )
        val first = viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
        harness.awaitTrue { viewModel.uiState.value.loaded }
        first.cancel()
        // The sharing runs on the dispatcher of its upstream, so the stop timeout passes in real time.
        harness.awaitTrue { stopped.isCompleted }

        val states = CopyOnWriteArrayList<CalendarUiState>()
        viewModel.uiState.onEach { states += it }.launchIn(viewModel.viewModelScope)
        harness.awaitTrue { collections == 2 }
        // Time for anything emitted before the schedule answers to reach the screen.
        repeat(40) {
            Thread.sleep(5)
            harness.runCurrent()
        }
        assertThat(viewModel.uiState.value.loaded).isTrue()

        second.complete(snapshot(later))
        harness.awaitTrue { viewModel.uiState.value.today == later }
        assertThat(states.all { it.loaded }).isTrue()
    }

    @Test
    fun theLoadingPlaceholderShowsTheRequestedMonth() {
        val source =
            object : ScheduleSource {
                override fun observeProjections(horizonDays: Long): Flow<ScheduleSnapshot> =
                    flow { awaitCancellation() }
            }
        val viewModel =
            harness.register(
                "calendar-loading-month",
                CalendarViewModel(source, memoryDevicePreferences(), Dispatchers.Default, clock = Clock.systemUTC()),
            )
        val month = YearMonth.now(Clock.systemUTC()).plusMonths(3)
        viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)

        viewModel.showMonth(month)

        harness.awaitTrue { viewModel.uiState.value.visibleMonth == month }
        assertThat(viewModel.uiState.value.loaded).isFalse()
    }

    private class ProjectingScheduleSource(
        private val today: LocalDate,
    ) : ScheduleSource {
        val requestedHorizons = CopyOnWriteArrayList<Long>()

        fun snapshot(horizonDays: Long): ScheduleSnapshot {
            val skeleton =
                ScheduleSkeleton(
                    "running",
                    "Running",
                    listOf(
                        SchedulePhase(
                            "phase",
                            "Base",
                            PhaseLength.Forever,
                            0,
                            listOf(
                                dk.rohden.denz.domain.schedule.ScheduleDay(
                                    "day",
                                    Instant.EPOCH,
                                    rest = false,
                                    sessions = listOf(ScheduleSession("run", "Run", null)),
                                ),
                            ),
                        ),
                    ),
                )
            val run = ProgramRun("run-running", "running", Instant.EPOCH, today)
            val zone = ZoneId.of("UTC")
            return ScheduleSnapshot(
                ScheduleDay(today, zone),
                listOf(ScheduleProjector.project(skeleton, run, today, today.plusDays(horizonDays), zone)),
            )
        }

        override fun observeProjections(horizonDays: Long): Flow<ScheduleSnapshot> {
            requestedHorizons += horizonDays
            return flowOf(snapshot(horizonDays))
        }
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
                    // Both runs begin today, so no earlier day is shown.
                    startDate = today,
                ),
                Projection(
                    "running",
                    "Running",
                    running,
                    dayEntries.filter { it.programId == "running" },
                    "run",
                    null,
                    false,
                    startDate = today,
                ),
            ),
        )
    }

    private fun run(
        id: String,
        programName: String,
        start: LocalDate,
    ) = ProgramRun("run-$id", id, Instant.EPOCH, start).also { check(programName.isNotBlank()) }

    private fun performed(
        programId: String,
        runId: String,
        logId: String,
        name: String,
        date: LocalDate,
    ) = Performed(
        occurrence = OccurrenceKey(runId, SlotKey("old", 0, "removed-day"), logId),
        programId = programId,
        logId = logId,
        startedAt = date.atTime(23, 30).atZone(ZoneId.of("Europe/Copenhagen")).toInstant(),
        zoneId = "Europe/Copenhagen",
        state = PerformedState.COMPLETED,
        displayName = name,
        programName = programId,
    )

    private fun monthDay(
        state: CalendarUiState,
        date: LocalDate,
    ) = state.monthModels
        .flatMap(CalendarMonthModel::days)
        .single { it.date == date }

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
