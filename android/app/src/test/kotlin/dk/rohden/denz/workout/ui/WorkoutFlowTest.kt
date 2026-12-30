package dk.rohden.denz.workout.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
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
import dk.rohden.denz.calendar.ui.CalendarViewMode
import dk.rohden.denz.calendar.ui.CalendarViewModel
import dk.rohden.denz.calendar.ui.SessionPreviewViewModel
import dk.rohden.denz.data.schedule.DayTicker
import dk.rohden.denz.data.schedule.ScheduleRepository
import dk.rohden.denz.data.schedule.ScheduleResumeEvents
import dk.rohden.denz.data.schedule.ScheduleWriter
import dk.rohden.denz.data.schedule.ScheduleZoneProvider
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.schedule.ScheduleProjector
import dk.rohden.denz.home.ui.WorkoutEntryViewModel
import dk.rohden.denz.navigation.DenzApp
import dk.rohden.denz.navigation.PlanGraph
import dk.rohden.denz.navigation.SessionPreviewDestination
import dk.rohden.denz.navigation.WorkoutRoute
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.schedule.ui.ScheduleActions
import dk.rohden.denz.schedule.ui.StartActions
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.SharingScopes
import dk.rohden.denz.testing.WorkoutFixture
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.emptyExercisesViewModel
import dk.rohden.denz.testing.emptyGymsViewModel
import dk.rohden.denz.testing.emptyProgramsViewModel
import dk.rohden.denz.testing.memoryDevicePreferences
import dk.rohden.denz.testing.rememberHomeViewModel
import dk.rohden.denz.testing.rememberProfileViewModel
import dk.rohden.denz.testing.sessionRow
import dk.rohden.denz.testing.string
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneOffset

private const val TIMEOUT_MILLIS = 5_000L

/** From the calendar and Home into a workout and back, over real storage. */
@RunWith(RobolectricTestRunner::class)
class WorkoutFlowTest {
    @get:Rule(order = 0)
    val data = MasterDataFixture()

    @get:Rule(order = 1)
    internal val sharing = SharingScopes()

    @get:Rule(order = 2)
    val rule = createComposeRule()

    private lateinit var navController: NavHostController
    private val workouts by lazy { WorkoutFixture(data, zone = ZoneOffset.UTC) }
    private val schedules by lazy {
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
            workoutLogging = workouts.bridge,
            dispatcher = Dispatchers.Default,
            calculateProjection =
                { skeleton, run, today, horizon, zone, decisions, performed ->
                    ScheduleProjector.project(skeleton, run, today, horizon, zone, decisions, performed)
                },
            sharingScope = sharing.create(),
        )
    }
    private val actions by lazy {
        ScheduleActions(
            schedules,
            ScheduleWriter(data.database, data.queue, data.clock, data.planWriter),
            data.clock,
            data.ids,
            data.scope,
        )
    }

    @Test
    fun startingTodaysSessionOpensItAndItShowsAsPerformedAndResumable() {
        workouts.startStrength()
        showPlan()

        val session = string(R.string.calendar_session_heading, "Strength", "Push")
        awaitText(session)
        rule.onNodeWithText(session).performClick()
        awaitText(string(R.string.program_start))
        rule.onNodeWithText(string(R.string.program_start)).performClick()

        awaitWorkoutScreen()
        awaitExercise("Barbell Bench press")
        rule.onNodeWithText("Push").assertIsDisplayed()
        rule.onNodeWithContentDescription("Dumbbell Chest fly").assertIsDisplayed()
        // The plan's targets: two sets of the press and one of the fly.
        rule.onAllNodes(hasText("8 reps · 132.28 lb", substring = true)).assertCountEquals(3)

        // The preview no longer offers Start, and the calendar counts the session as performed.
        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).performClick()
        rule.onNodeWithTag("session_preview_screen").assertIsDisplayed()
        rule.onNodeWithText(string(R.string.program_start)).assertDoesNotExist()
        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).performClick()
        awaitText(string(R.string.calendar_status_done))

        rule.navigationItem(R.string.home_title).performClick()
        val resume = string(R.string.workout_resume, "Push · Barbell Bench press")
        awaitText(resume)
        rule.onNodeWithText(string(R.string.workout_start_empty)).assertDoesNotExist()
        rule.onNodeWithText(resume).performScrollTo().performClick()
        awaitExercise("Dumbbell Chest fly")
    }

    @Test
    fun startEarlyOnALaterSessionStartsItsWorkout() {
        workouts.startStrength(startDay = LocalDate.now(data.clock).plusDays(2))
        showPlan()

        val session = string(R.string.calendar_session_heading, "Strength", "Push")
        awaitText(session)
        rule.onAllNodesWithText(session)[0].performClick()
        awaitText(string(R.string.schedule_start_early))
        rule.onNodeWithText(string(R.string.schedule_start_early)).performClick()

        awaitWorkoutScreen()
        awaitExercise("Barbell Bench press")
    }

    @Test
    fun startingPullTwoDaysAheadAndMovingTheSkippedSessionsShowsItPerformedToday() {
        workouts.startStrength()
        data.insertDays(dayRow("pull-day", "strength", "base", position = 2))
        data.insertSessions(sessionRow("pull", "strength", "pull-day", name = "Pull"))
        showPlan()

        val pull = string(R.string.calendar_session_heading, "Strength", "Pull")
        awaitText(pull)
        rule.onAllNodesWithText(pull)[0].performClick()
        awaitText(string(R.string.schedule_start_early))
        rule.onNodeWithText(string(R.string.schedule_start_early)).performClick()
        awaitText(string(R.string.schedule_start_ahead_move))
        rule.onNodeWithText(string(R.string.schedule_start_ahead_move)).performClick()
        rule
            .onNode(
                hasText(string(R.string.schedule_start_early)) and
                    hasAnyAncestor(hasTestTag("schedule_start_ahead_sheet")),
            ).performScrollTo()
            .performClick()

        awaitWorkoutScreen()
        assertThat(
            workouts.store.workout.value
                ?.occurrence
                ?.sessionId,
        ).isEqualTo("pull")
        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).performClick()
        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).performClick()
        val performedToday = hasText(pull) and hasText(string(R.string.calendar_status_done))
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodes(performedToday).fetchSemanticsNodes().size == 1 }
        val today = LocalDate.now(data.clock).toEpochDay()
        val performed = workouts.first(workouts.bridge.observePerformedInRange(today, today))
        assertThat(performed.map { it.occurrence?.sessionId }).isEqualTo(listOf<String?>("pull"))
    }

    @Test
    fun anEmptyWorkoutStartsFromHomeIsRenamedAndShowsInTheOtherRow() {
        showPlan()
        rule.navigationItem(R.string.home_title).performClick()
        awaitText(string(R.string.workout_start_empty))
        rule.onNodeWithText(string(R.string.workout_start_empty)).performScrollTo().performClick()

        awaitText(string(R.string.workout_no_exercises))
        rule.onNodeWithText(string(R.string.workout_quick_name)).assertIsDisplayed()
        rule.onNodeWithContentDescription(string(R.string.action_more_options)).performClick()
        rule.onNodeWithText(string(R.string.workout_rename)).performClick()
        rule.onNodeWithText(string(R.string.name_editor_label)).performTextReplacement("Hotel gym")
        awaitText("Hotel gym")

        rule.runOnIdle { navController.popBackStack() }
        rule.navigationItem(R.string.plan_title).performClick()
        val other = string(R.string.calendar_session_heading, string(R.string.calendar_other_program), "Hotel gym")
        awaitText(other)
    }

    private fun awaitText(text: String) =
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun awaitWorkoutScreen() =
        rule.waitUntil(TIMEOUT_MILLIS) {
            // Reading the back stack alone does not run the main looper.
            rule.waitForIdle()
            navController.currentDestination?.hasRoute<WorkoutRoute>() == true
        }

    private fun awaitExercise(name: String) =
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.onAllNodesWithContentDescription(name).fetchSemanticsNodes().isNotEmpty()
        }

    private fun showPlan() {
        val calendar =
            CalendarViewModel(
                schedules,
                memoryDevicePreferences(),
                Dispatchers.Unconfined,
                workouts.bridge,
                actions,
                clock = data.clock,
            )
        calendar.setViewMode(CalendarViewMode.LIST)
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
                            sessionPreviewViewModelProvider = { previewViewModel(it) },
                            workoutEntryViewModelProvider = { entryViewModel() },
                            workoutViewModelProvider = { workoutViewModel(it) },
                        )
                    }
                }
            }
        }
        rule.runOnIdle { navController.navigate(PlanGraph) }
    }

    @Composable
    private fun entryViewModel(): WorkoutEntryViewModel =
        viewModel { WorkoutEntryViewModel(workouts.store, workouts.starter, data.exerciseRepository) }

    @Composable
    private fun workoutViewModel(entry: NavBackStackEntry): WorkoutViewModel {
        val destination = entry.toRoute<WorkoutRoute>()
        return viewModel(entry) {
            WorkoutViewModel(
                SavedStateHandle(mapOf("workoutId" to destination.workoutId)),
                workouts.store,
                data.exerciseRepository,
                data.programRepository,
                Dispatchers.Default,
            )
        }
    }

    @Composable
    private fun previewViewModel(entry: NavBackStackEntry): SessionPreviewViewModel {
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
                schedules = schedules,
                programs = data.programRepository,
                workoutLogging = workouts.bridge,
                scheduleActions = actions,
                startActions = StartActions(workouts.bridge, actions),
                recoveryAdapter = null,
                clock = data.clock,
                dispatcher = Dispatchers.Default,
            )
        }
    }
}
