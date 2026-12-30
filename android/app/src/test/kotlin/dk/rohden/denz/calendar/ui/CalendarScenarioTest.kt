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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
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

/** Spec scenarios over several programs, a moved session and a restart. */
class CalendarScenarioTest {
    private val harness = ViewModelHarness {}

    @After
    fun close() = harness.close()

    @Test
    fun aCoveredDayThatAMoveEmptiedIsRestInTheMonthAndInTheList() {
        val today = LocalDate.of(2027, 1, 4)
        val run = ProgramRun("run-strength", "strength", Instant.EPOCH, today)
        val moved =
            ProjectionEntry.Session(
                programId = run.programId,
                programName = "Strength",
                date = today.plusDays(2),
                occurrence = OccurrenceKey(run.id, SlotKey("base", 0, "day"), "push"),
                sessionId = "push",
                name = "Push",
                timeOfDayMinutes = null,
                status = SessionStatus.PLANNED,
                position = SessionPosition("Strength", "base", "Base", 1, 1, 0, 1, 1),
                planOrder = 0,
            )
        val projection = Projection(run.programId, "Strength", run, listOf(moved), "base", today.plusDays(2), false)

        val state =
            ScheduleSnapshot(ScheduleDay(today, ZoneId.of("UTC")), listOf(projection))
                .toCalendarUiState(DayOfWeek.MONDAY)

        assertThat(state.agenda.filterIsInstance<CalendarAgendaRow.RestRun>().map { it.from to it.through })
            .containsExactly(today to today.plusDays(1))
        val day =
            state.monthModels
                .single { it.month == YearMonth.from(today) }
                .days
                .single { it.date == today }
        assertThat(day.programs.single().sessions).isEmpty()
    }

    @Test
    fun theStoredListViewOpensAgainAfterTheViewModelRestarts() {
        val today = LocalDate.of(2027, 1, 4)
        val preferences = memoryDevicePreferences()

        fun open(key: String) =
            harness
                .register(
                    key,
                    CalendarViewModel(
                        source(ScheduleSnapshot(ScheduleDay(today, ZoneId.of("UTC")), emptyList())),
                        preferences,
                        Dispatchers.Default,
                        clock = Clock.systemUTC(),
                    ),
                ).also { model -> model.uiState.onEach { }.launchIn(model.viewModelScope) }

        val first = open("calendar-first")
        harness.awaitTrue { first.uiState.value.loaded }
        first.setViewMode(CalendarViewMode.LIST)
        harness.awaitTrue { first.uiState.value.viewMode == CalendarViewMode.LIST }
        harness.runCurrent()
        harness.store.clear()

        val second = open("calendar-second")
        harness.awaitTrue { second.uiState.value.loaded }

        assertThat(second.uiState.value.viewMode).isEqualTo(CalendarViewMode.LIST)
    }

    @Test
    fun swipingThroughTwelveMonthsShowsTheSessionsOfThreeProgramsInEachMonth() {
        val today = LocalDate.of(2027, 1, 4)
        val zone = ZoneId.of("UTC")

        fun program(
            id: String,
            length: PhaseLength,
        ): Projection {
            val days =
                listOf(
                    dk.rohden.denz.domain.schedule.ScheduleDay(
                        "$id-day",
                        Instant.EPOCH,
                        rest = false,
                        sessions = listOf(ScheduleSession("$id-session", id, null)),
                    ),
                ) +
                    (1..6).map {
                        dk.rohden.denz.domain.schedule
                            .ScheduleDay("$id-rest-$it", Instant.EPOCH, true, emptyList())
                    }
            val skeleton = ScheduleSkeleton(id, id, listOf(SchedulePhase("$id-phase", "Base", length, 0, days)))
            val run = ProgramRun("run-$id", id, Instant.EPOCH, today)
            return ScheduleProjector.project(skeleton, run, today, today.plusDays(400), zone)
        }
        val source =
            source(
                ScheduleSnapshot(
                    ScheduleDay(today, zone),
                    listOf(
                        program("endless", PhaseLength.Forever),
                        program("long", PhaseLength.Repeat(60)),
                        program("other", PhaseLength.Repeat(58)),
                    ),
                ),
            )
        val viewModel =
            harness.register(
                "calendar-year",
                CalendarViewModel(source, memoryDevicePreferences(), Dispatchers.Default, clock = Clock.systemUTC()),
            )
        viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
        harness.awaitTrue { viewModel.uiState.value.today == today }

        (0L until 12L).forEach { offset ->
            val month = YearMonth.from(today).plusMonths(offset)
            viewModel.showMonth(month)
            harness.awaitTrue {
                viewModel.uiState.value.visibleMonth == month &&
                    viewModel.uiState.value.monthModels
                        .any { it.month == month }
            }
            val shown =
                viewModel.uiState.value.monthModels
                    .first { it.month == month }
                    .days
                    .filter { it.belongsToMonth }
                    .flatMap { it.sessions }
                    .mapTo(mutableSetOf()) { it.programId }
            assertThat(shown).isEqualTo(setOf("endless", "long", "other"))
        }
    }

    private fun source(snapshot: ScheduleSnapshot) =
        object : ScheduleSource {
            override fun observeProjections(horizonDays: Long) = flowOf(snapshot)
        }
}
