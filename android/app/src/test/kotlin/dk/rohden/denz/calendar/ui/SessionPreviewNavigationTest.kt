package dk.rohden.denz.calendar.ui

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.data.program.start
import dk.rohden.denz.data.schedule.DayTicker
import dk.rohden.denz.data.schedule.ScheduleRepository
import dk.rohden.denz.data.schedule.ScheduleResumeEvents
import dk.rohden.denz.data.schedule.ScheduleWriter
import dk.rohden.denz.data.schedule.ScheduleZoneProvider
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.schedule.ScheduleProjector
import dk.rohden.denz.navigation.DenzApp
import dk.rohden.denz.navigation.PlanGraph
import dk.rohden.denz.navigation.PlanRoute
import dk.rohden.denz.navigation.SessionPreviewDestination
import dk.rohden.denz.schedule.ui.ScheduleActions
import dk.rohden.denz.schedule.ui.StartActions
import dk.rohden.denz.testing.FakeWorkoutLoggingBridge
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.SharingScopes
import dk.rohden.denz.testing.blockRow
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.emptyExercisesViewModel
import dk.rohden.denz.testing.emptyGymsViewModel
import dk.rohden.denz.testing.emptyProgramsViewModel
import dk.rohden.denz.testing.memoryDevicePreferences
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.rememberHomeViewModel
import dk.rohden.denz.testing.rememberProfileViewModel
import dk.rohden.denz.testing.sessionRow
import dk.rohden.denz.testing.string
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class SessionPreviewNavigationTest {
    @get:Rule(order = 0)
    val data = MasterDataFixture()

    @get:Rule(order = 1)
    internal val sharing = SharingScopes()

    @get:Rule(order = 2)
    val rule = createComposeRule()

    @Test
    fun todaysAgendaSessionOpensPreviewAndBackReturnsToAgenda() {
        val today = LocalDate.now(data.clock)
        val (calendar, dependencies) = createProgram(today)
        calendar.setViewMode(CalendarViewMode.LIST)
        val navController = showPlan(calendar, dependencies)

        // The agenda is calculated off the main thread, which the rule does not wait for.
        rule.waitUntil(5_000) {
            rule
                .onAllNodesWithText(string(R.string.calendar_session_heading, "Strength", "Pull"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        rule.onNodeWithText(string(R.string.calendar_session_heading, "Strength", "Pull")).performClick()

        rule.onNodeWithTag("session_preview_screen").assertIsDisplayed()
        assertThat(navController.currentBackStackEntry?.toRoute<SessionPreviewDestination>()?.sessionId)
            .isEqualTo("pull")
        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).performClick()

        rule.onNodeWithText(string(R.string.calendar_session_heading, "Strength", "Pull")).assertIsDisplayed()
        rule.runOnIdle { assertThat(navController.currentDestination?.hasRoute<PlanRoute>()).isEqualTo(true) }
    }

    @Test
    fun futureMonthDaySheetSessionOpensPreviewAndBackReturnsToMonth() {
        val today = LocalDate.now(data.clock)
        val (calendar, dependencies) = createProgram(today)
        val navController = showPlan(calendar, dependencies)
        val future = today.plusDays(2)

        // The empty grid shows before the schedule is loaded, so wait for the session in the cell.
        rule.waitUntil(5_000) {
            rule
                .onAllNodes(hasTestTag(dayTag(future)) and hasContentDescription("Legs", substring = true))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        rule.onNodeWithTag(dayTag(future)).performClick()
        rule.onNodeWithTag("calendar_day_sheet").assertIsDisplayed()
        rule.onNodeWithText(string(R.string.calendar_session_heading, "Strength", "Legs")).performClick()

        rule.onNodeWithTag("session_preview_screen").assertIsDisplayed()
        assertThat(navController.currentBackStackEntry?.toRoute<SessionPreviewDestination>()?.sessionId)
            .isEqualTo("legs")
        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).performClick()

        rule.onNodeWithTag("calendar_month_pager").assertIsDisplayed()
        rule.onNodeWithTag("calendar_day_sheet").assertDoesNotExist()
        rule.onNodeWithTag(dayTag(future)).assertIsDisplayed()
        rule.runOnIdle { assertThat(navController.currentDestination?.hasRoute<PlanRoute>()).isEqualTo(true) }
    }

    private fun createProgram(startDay: LocalDate): Pair<CalendarViewModel, PreviewDependencies> {
        data.seed()
        data.insert(programRow("strength", "Strength"))
        data.insertPhases(phaseRow("base", "strength", name = "Base"))
        data.insertDays(dayRow("pull-day", "strength", "base", position = 0))
        data.insertDays(dayRow("rest-one", "strength", "base", position = 1, rest = true))
        data.insertDays(dayRow("legs-day", "strength", "base", position = 2))
        data.insertSessions(sessionRow("pull", "strength", "pull-day", name = "Pull"))
        data.insertSessions(sessionRow("legs", "strength", "legs-day", name = "Legs"))
        runBlocking { assertThat(data.planWriter.start("strength", startDay).await()).isEqualTo(true) }

        val workoutLogging = FakeWorkoutLoggingBridge()
        val schedules =
            ScheduleRepository(
                database = data.database,
                programs = data.programRepository,
                ticker =
                    DayTicker(
                        ApplicationProvider.getApplicationContext(),
                        data.clock,
                        Dispatchers.Default,
                        ScheduleZoneProvider { ZoneOffset.UTC },
                        ScheduleResumeEvents { {} },
                    ),
                workoutLogging = workoutLogging,
                dispatcher = Dispatchers.Default,
                calculateProjection =
                    { skeleton, run, today, horizon, zone, decisions, performed ->
                        ScheduleProjector.project(skeleton, run, today, horizon, zone, decisions, performed)
                    },
                sharingScope = sharing.create(),
            )
        val actions =
            ScheduleActions(
                schedules,
                ScheduleWriter(data.database, data.queue, data.clock, data.planWriter),
                data.clock,
                data.ids,
                data.scope,
            )
        val dependencies = PreviewDependencies(schedules, actions, workoutLogging)
        return CalendarViewModel(
            schedules,
            memoryDevicePreferences(),
            Dispatchers.Unconfined,
            workoutLogging,
            actions,
            clock = Clock.systemUTC(),
        ) to dependencies
    }

    private fun showPlan(
        calendar: CalendarViewModel,
        dependencies: PreviewDependencies,
    ): NavHostController {
        lateinit var navController: NavHostController
        rule.setContent {
            navController = rememberNavController()
            DenzTheme {
                ProvideRegionalSettings {
                    val regional = LocalRegionalSettings.current
                    CompositionLocalProvider(
                        LocalRegionalSettings provides regional.copy(datePattern = "EEEE, d MMMM yyyy"),
                    ) {
                        DenzApp(
                            navController = navController,
                            homeViewModelProvider = { rememberHomeViewModel() },
                            profileViewModelProvider = { rememberProfileViewModel() },
                            exercisesViewModelProvider = { emptyExercisesViewModel() },
                            gymsViewModelProvider = { emptyGymsViewModel() },
                            programsViewModelProvider = { emptyProgramsViewModel() },
                            calendarViewModelProvider = { remember(it) { calendar } },
                            sessionPreviewViewModelProvider = { entry -> previewViewModel(entry, dependencies) },
                        )
                    }
                }
            }
        }
        rule.runOnIdle { navController.navigate(PlanGraph) }
        return navController
    }

    @androidx.compose.runtime.Composable
    private fun previewViewModel(
        entry: NavBackStackEntry,
        dependencies: PreviewDependencies,
    ): SessionPreviewViewModel {
        val destination = entry.toRoute<SessionPreviewDestination>()
        return viewModel(entry) {
            SessionPreviewViewModel(
                savedState =
                    SavedStateHandle(
                        mapOf(
                            "runId" to destination.runId,
                            "phaseId" to destination.phaseId,
                            "iteration" to destination.iteration,
                            "dayId" to destination.dayId,
                            "sessionId" to destination.sessionId,
                        ),
                    ),
                schedules = dependencies.schedules,
                programs = data.programRepository,
                workoutLogging = dependencies.workoutLogging,
                scheduleActions = dependencies.actions,
                startActions = StartActions(dependencies.workoutLogging, dependencies.actions),
                recoveryAdapter = null,
                clock = data.clock,
                dispatcher = kotlinx.coroutines.Dispatchers.Default,
            )
        }
    }

    private fun dayTag(date: LocalDate) = "calendar_day_${date.toEpochDay()}_${date.year}-${date.monthValue}"

    private data class PreviewDependencies(
        val schedules: ScheduleRepository,
        val actions: ScheduleActions,
        val workoutLogging: FakeWorkoutLoggingBridge,
    )
}
