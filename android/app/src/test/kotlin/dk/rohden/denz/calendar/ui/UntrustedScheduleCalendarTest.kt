package dk.rohden.denz.calendar.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.data.program.start
import dk.rohden.denz.data.schedule.ScheduleDay
import dk.rohden.denz.data.schedule.ScheduleDecisionEntity
import dk.rohden.denz.data.schedule.ScheduleSnapshot
import dk.rohden.denz.data.schedule.ScheduleSource
import dk.rohden.denz.data.schedule.toDecisionOrNull
import dk.rohden.denz.data.schedule.toEntity
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.schedule.Decision
import dk.rohden.denz.domain.schedule.ProgramRun
import dk.rohden.denz.domain.schedule.ScheduleProjector
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.memoryDevicePreferences
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import dk.rohden.denz.testing.string
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class UntrustedScheduleCalendarTest {
    @get:Rule
    val rule = createComposeRule()

    private val data = MasterDataFixture()
    private val viewModels = ViewModelStore()
    private val viewModelJobs = mutableListOf<Job>()

    @After
    fun close() {
        viewModels.clear()
        runBlocking { withTimeout(10_000) { viewModelJobs.forEach { it.join() } } }
        data.close()
    }

    @Test
    fun malformedStoredScheduleRowsDoNotPreventCalendarRendering() {
        val today = LocalDate.of(2026, 12, 20)
        val viewModel = calendarViewModel(malformedScheduleSource(today))
        viewModel.setViewMode(CalendarViewMode.LIST)

        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    CalendarRoute(viewModel, PaddingValues(), onGoToPrograms = {})
                }
            }
        }

        rule.waitUntil(10_000L) {
            viewModel.uiState.value.agenda
                .filterIsInstance<CalendarAgendaRow.Day>()
                .flatMap { it.sessions }
                .any { it.sessionName == "Push" }
        }
        rule.onNodeWithText(string(R.string.calendar_session_heading, "Strength", "Push")).assertIsDisplayed()
    }

    private fun malformedScheduleSource(today: LocalDate): ScheduleSource {
        data.insert(programRow("strength", "Strength"))
        data.insertPhases(phaseRow("base", "strength", name = "Base"))
        data.insertDays(dayRow("day", "strength", "base"))
        data.insertSessions(sessionRow("session", "strength", "day", name = "Push"))
        assertThat(runBlocking { data.planWriter.start("strength", today).await() }).isEqualTo(true)
        val runRow =
            runBlocking {
                data.database
                    .programRunDao()
                    .findLiveForProgram("strength")
                    .single()
            }
        val run = ProgramRun(runRow.id, runRow.programId, runRow.createdAt, today)
        val valid =
            Decision
                .MoveDay(
                    "template",
                    data.clock.instant(),
                    dk.rohden.denz.domain.schedule
                        .SlotKey("base", 0, "day"),
                    today.plusDays(1),
                    today,
                ).toEntity("strength", run.id)
        insertMalformedDecisions(valid)

        val skeleton = checkNotNull(runBlocking { data.programRepository.observeSkeleton("strength").first() })
        val decisions =
            runBlocking { data.database.scheduleDecisionDao().findLiveForProgram("strength") }
                .mapNotNull { it.toDecisionOrNull() }
        val projection =
            ScheduleProjector.project(skeleton, run, today, today.plusDays(10), ZoneOffset.UTC, decisions)
        val snapshot = ScheduleSnapshot(ScheduleDay(today, ZoneOffset.UTC), listOf(projection))
        assertThat(
            snapshot.projections
                .single()
                .sessions
                .single()
                .name,
        ).isEqualTo("Push")
        return object : ScheduleSource {
            override fun observeProjections(horizonDays: Long): Flow<ScheduleSnapshot> = flowOf(snapshot)
        }
    }

    private fun insertMalformedDecisions(valid: ScheduleDecisionEntity) {
        runBlocking {
            val dao = data.database.scheduleDecisionDao()
            dao.insert(valid.copy(id = "unknown-kind", kind = "future_schedule_action"))
            dao.insert(valid.copy(id = "negative-target", targetDay = -1))
            dao.insert(
                valid.copy(
                    id = "extreme-iteration",
                    kind = "skip_session",
                    sessionId = "session",
                    iteration = Int.MAX_VALUE,
                ),
            )
            dao.insert(valid.copy(id = "out-of-range-decided-day", decidedDay = Long.MAX_VALUE))
        }
    }

    private fun calendarViewModel(source: ScheduleSource): CalendarViewModel =
        ViewModelProvider(
            viewModels,
            object : ViewModelProvider.Factory {
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    modelClass.cast(
                        CalendarViewModel(
                            source,
                            memoryDevicePreferences(),
                            Dispatchers.Default,
                            clock = Clock.systemUTC(),
                        ),
                    )!!
            },
        )["malformed-calendar", CalendarViewModel::class.java]
            .also { viewModel ->
                viewModelJobs += viewModel.viewModelScope.coroutineContext.job
            }
}
