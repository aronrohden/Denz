package dk.rohden.denz.workout.ui

import android.content.Context
import android.os.Looper
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isTrue
import dk.rohden.denz.R
import dk.rohden.denz.calendar.ui.CalendarViewMode
import dk.rohden.denz.calendar.ui.CalendarViewModel
import dk.rohden.denz.calendar.ui.SessionPreviewViewModel
import dk.rohden.denz.data.gym.GymWeights
import dk.rohden.denz.data.schedule.DayTicker
import dk.rohden.denz.data.schedule.ScheduleRepository
import dk.rohden.denz.data.schedule.ScheduleResumeEvents
import dk.rohden.denz.data.schedule.ScheduleWriter
import dk.rohden.denz.data.schedule.ScheduleZoneProvider
import dk.rohden.denz.data.workout.ClosedWorkouts
import dk.rohden.denz.data.workout.HistoryReader
import dk.rohden.denz.data.workout.WorkoutRepository
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.schedule.ScheduleProjector
import dk.rohden.denz.domain.workout.AddExercise
import dk.rohden.denz.domain.workout.CurrentRules
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutSet
import dk.rohden.denz.exercises.ui.ExercisePickerViewModel
import dk.rohden.denz.home.ui.WorkoutEntryViewModel
import dk.rohden.denz.logdetail.ui.LogDetailViewModel
import dk.rohden.denz.navigation.DenzApp
import dk.rohden.denz.navigation.LogDetailRoute
import dk.rohden.denz.navigation.PlanGraph
import dk.rohden.denz.navigation.ProvideWorkoutUndo
import dk.rohden.denz.navigation.SessionPreviewDestination
import dk.rohden.denz.navigation.WorkoutRoute
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.schedule.ui.ScheduleActions
import dk.rohden.denz.schedule.ui.StartActions
import dk.rohden.denz.sync.data.UndoWindow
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Duration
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
    private lateinit var backDispatcher: OnBackPressedDispatcher
    private val closed by lazy { ClosedWorkouts(workouts.store) }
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
    @Config(qualifiers = "h1100dp")
    fun startingTodaysSessionOpensItAndItShowsAsPerformedAndResumable() {
        workouts.startStrength()
        showPlan()

        val session = string(R.string.calendar_session_heading, "Strength", "Push")
        awaitText(session)
        rule.onNodeWithText(session).performClick()
        awaitText(string(R.string.program_start))
        val preview =
            rule.runOnIdle {
                checkNotNull(
                    navController.currentBackStackEntry,
                ).toRoute<SessionPreviewDestination>()
            }
        rule.onNodeWithText(string(R.string.program_start)).performClick()

        awaitWorkoutScreen()
        awaitExercise("Barbell Bench press")
        rule.onNodeWithText("Push").assertIsDisplayed()
        // The plan's targets: two sets of the press and, once shown, one of the fly.
        rule.onNodeWithText("Dumbbell Chest fly").performClick()
        rule.onAllNodes(hasText("8 reps · 132.28 lb", substring = true)).assertCountEquals(3)

        // The calendar counts the session as performed, and its preview no longer offers Start.
        rule.onNodeWithContentDescription(string(R.string.workout_minimise)).performClick()
        awaitText(string(R.string.calendar_status_done))
        rule.runOnIdle { navController.navigate(preview) }
        awaitTag("session_preview_screen")
        awaitExercise("Barbell Bench press")
        rule.onNodeWithText(string(R.string.program_start)).assertDoesNotExist()
        rule.onNodeWithText(string(R.string.schedule_start_early)).assertDoesNotExist()
        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).performClick()

        rule.navigationItem(R.string.home_title).performClick()
        val resume = string(R.string.workout_resume, "Push · Barbell Bench press")
        awaitText(resume)
        rule.onNodeWithText(string(R.string.workout_start_empty)).assertDoesNotExist()
        rule.onNodeWithText(resume).performScrollTo().performClick()
        awaitExercise("Barbell Bench press")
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
        rule.onNodeWithContentDescription(string(R.string.workout_minimise)).performClick()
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

    @Test
    fun theWorkoutScreenHidesTheNavigationBarAndKeepsSetDoneInPlaceWhileScrolling() {
        startFromHome()

        rule.navigationItem(R.string.home_title).assertDoesNotExist()
        rule.navigationItem(R.string.plan_title).assertDoesNotExist()
        val button = rule.onNodeWithText(string(R.string.workout_set_done))
        val screen = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val atRest = button.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        // In the bottom thumb zone.
        assertThat(atRest.center.y > screen.height * 0.75f).isTrue()

        rule.onNodeWithTag(WORKOUT_CONTENT_TAG).performScrollToNode(hasText("Set 8"))

        rule.onNodeWithText("Set 8").assertIsDisplayed()
        assertThat(button.assertIsDisplayed().fetchSemanticsNode().boundsInRoot).isEqualTo(atRest)
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun aTabletShowsNoNavigationRailOnTheWorkoutScreen() {
        startFromHome()

        rule.navigationItem(R.string.home_title).assertDoesNotExist()
        rule.navigationItem(R.string.profile_title).assertDoesNotExist()
        rule.onNodeWithText(string(R.string.workout_set_done)).assertIsDisplayed()
    }

    @Test
    fun backFromAWorkoutStartedInTheSessionPreviewShowsTheCalendarAndKeepsItActive() {
        workouts.startStrength()
        startPushFromPlan()

        rule.runOnIdle { backDispatcher.onBackPressed() }

        rule.onNodeWithTag("session_preview_screen").assertDoesNotExist()
        awaitText(string(R.string.calendar_status_done))
        rule.navigationItem(R.string.plan_title).assertIsDisplayed()
        assertThat(workouts.store.workout.value).isNotNull()
    }

    @Test
    fun aBackGesturePreviewsThePreviousScreenAndCancellingKeepsTheWorkout() {
        workouts.startStrength()
        startPushFromPlan()
        val title = rule.onNodeWithText("Push")
        val atRest = title.fetchSemanticsNode().boundsInRoot

        rule.runOnIdle {
            backDispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_LEFT))
            backDispatcher.dispatchOnBackProgressed(BackEventCompat(0f, 0f, 0.5f, BackEventCompat.EDGE_LEFT))
        }
        rule.waitForIdle()

        rule.onNodeWithText(string(R.string.calendar_status_done)).assertExists()
        assertThat(rule.onNodeWithText("Push").fetchSemanticsNode().boundsInRoot).isNotEqualTo(atRest)

        rule.runOnIdle { backDispatcher.dispatchOnBackCancelled() }
        rule.waitForIdle()

        assertThat(rule.onNodeWithText("Push").fetchSemanticsNode().boundsInRoot).isEqualTo(atRest)
        rule.onNodeWithText(string(R.string.calendar_status_done)).assertDoesNotExist()
        rule.onNodeWithText(string(R.string.workout_set_done)).assertIsDisplayed()
    }

    @Test
    fun setDoneThenUndoThenACorrectionOfACompletedSet() {
        workouts.startStrength()
        startPushFromPlan()

        rule.onNodeWithText(string(R.string.workout_set_done)).performClick()
        awaitText(string(R.string.action_undo))
        rule.onNodeWithText(string(R.string.action_undo)).performClick()
        rule.waitUntil(TIMEOUT_MILLIS) { statuses().first() == SetStatus.Known.PENDING }
        rule.onNodeWithText(string(R.string.action_undo)).assertDoesNotExist()

        rule.onNodeWithText(string(R.string.workout_set_done)).performClick()
        rule.waitUntil(TIMEOUT_MILLIS) { statuses().first() == SetStatus.Known.COMPLETED }
        // On the set itself: a tap on what it is compared with opens the details instead.
        rule.onNodeWithText("Set 1", useUnmergedTree = true).performClick()
        rule.onAllNodesWithText("Reps")[0].performTextReplacement("7")
        // The pause in typing after which the value is stored.
        rule.runOnIdle { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300)) }

        rule.waitUntil(TIMEOUT_MILLIS) { storedSets().first().values.reps == 7 }
        assertThat(storedSets().first().status).isEqualTo(SetStatus.Known.COMPLETED)
        rule.onNode(hasText("Set 1") and hasText("7 reps", substring = true)).assertIsDisplayed()
    }

    @Test
    fun leavingTheScreenRightAfterTypingKeepsTheValue() {
        workouts.startStrength()
        startPushFromPlan()

        rule.onNodeWithText("Reps").performTextReplacement("7")
        rule.onNodeWithContentDescription(string(R.string.workout_minimise)).performClick()

        rule.waitUntil(TIMEOUT_MILLIS) { storedSets().first().values.reps == 7 }
    }

    @Test
    fun theHelpOfAnExerciseAsksForTheWeakerSideAndASetHasOneValuePerField() {
        workouts.startStrength()
        startPushFromPlan()

        rule.onAllNodesWithText("Reps").assertCountEquals(1)
        rule.onNodeWithContentDescription(string(R.string.workout_help)).performClick()

        rule.onNode(hasText("log the weaker side", substring = true)).assertIsDisplayed()
    }

    @Test
    fun anExerciseWithoutValuesShowsAHintAndSetDoneWaitsForThem() {
        data.seed()
        data.addChestExercise("press", "Bench press")
        startQuickWithSets(1)

        rule.onNodeWithText(string(R.string.workout_set_done)).assertIsNotEnabled()
        rule.onNodeWithText("Enter reps and weight").assertIsDisplayed()

        rule.onNodeWithText("Reps").performTextReplacement("8")
        rule.onNodeWithText("Weight (lb)").performTextReplacement("1,5,0")
        awaitText(string(R.string.decimal_error_malformed))
        rule.onNodeWithText("Weight (lb)").performTextReplacement("100")

        rule.waitUntil(TIMEOUT_MILLIS) { isEnabled(string(R.string.workout_set_done)) }
    }

    @Test
    fun whenNothingIsPendingFinishWorkoutCompletesItAndOpensTheLogWhichCanUndoIt() {
        workouts.startStrength()
        startPushFromPlan()
        repeat(3) { done ->
            rule.onNodeWithText(string(R.string.workout_set_done)).performClick()
            rule.waitUntil(TIMEOUT_MILLIS) { statuses().count { it == SetStatus.Known.COMPLETED } == done + 1 }
        }
        val id = checkNotNull(workouts.store.workout.value).id

        awaitText(string(R.string.workout_finish_workout))
        rule.onNodeWithText(string(R.string.workout_finish_workout)).performClick()

        awaitDestination<LogDetailRoute>()
        rule.waitUntil(TIMEOUT_MILLIS) { workouts.stored(id)?.log?.state == "completed" }
        awaitExercise("Dumbbell Chest fly")
        awaitText("Push finished")

        rule.onNodeWithText(string(R.string.action_undo)).performClick()

        awaitWorkoutScreen()
        awaitText(string(R.string.workout_finish_workout))
        rule.waitUntil(TIMEOUT_MILLIS) { workouts.stored(id)?.log?.state == "active" }
    }

    @Test
    fun finishingEarlySkipsThePendingSetsAndBackFromTheLogReturnsToTheCalendar() {
        workouts.startStrength()
        startPushFromPlan()
        val id = checkNotNull(workouts.store.workout.value).id

        rule.onNodeWithContentDescription(string(R.string.workout_finish)).performClick()

        awaitDestination<LogDetailRoute>()
        rule.waitUntil(TIMEOUT_MILLIS) { workouts.stored(id)?.log?.state == "completed" }
        assertThat(
            workouts
                .stored(id)!!
                .sets
                .map { it.status }
                .distinct(),
        ).isEqualTo(listOf("skipped"))
        awaitExercise(string(R.string.workout_status_skipped))
        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).performClick()
        awaitText(string(R.string.calendar_status_done))
    }

    @Test
    fun discardingLeavesTheWorkoutAndUndoBringsItBack() {
        workouts.startStrength()
        startPushFromPlan()
        val id = checkNotNull(workouts.store.workout.value).id

        rule.onNodeWithContentDescription(string(R.string.action_more_options)).performClick()
        rule.onNodeWithText(string(R.string.workout_discard)).performClick()

        rule.waitUntil(TIMEOUT_MILLIS) { workouts.stored(id)?.log?.deletedAt != null }
        awaitText("Push discarded")
        rule.onNodeWithText(string(R.string.calendar_status_done)).assertDoesNotExist()

        rule.onNodeWithText(string(R.string.action_undo)).performClick()

        rule.waitUntil(TIMEOUT_MILLIS) { workouts.stored(id)?.log?.deletedAt == null }
        awaitText(string(R.string.calendar_status_done))
        assertThat(
            workouts.store.workout.value
                ?.id,
        ).isEqualTo(id)
    }

    @Test
    fun skippingAnExerciseFromChangeMovesOnAndUndoBringsItBack() {
        workouts.startStrength()
        startPushFromPlan()

        rule.onNodeWithText(string(R.string.workout_change)).performClick()
        rule.onNodeWithText(string(R.string.workout_skip_exercise)).performClick()

        rule.waitUntil(TIMEOUT_MILLIS) { statuses().count { it == SetStatus.Known.SKIPPED } == 2 }
        awaitText("Barbell Bench press skipped")

        rule.onNodeWithText(string(R.string.action_undo)).performClick()

        rule.waitUntil(TIMEOUT_MILLIS) { statuses().all { it == SetStatus.Known.PENDING } }
        assertThat(currentExercise()).isEqualTo("press")
    }

    @Test
    @Config(qualifiers = "h1100dp")
    fun aLongPressSkipsOneSetAndReopenMakesItPendingAndCurrentAgain() {
        workouts.startStrength()
        startPushFromPlan()

        rule.onNodeWithText("Set 2", useUnmergedTree = true).performTouchInput { longClick() }
        rule.onNodeWithText(string(R.string.workout_skip_set)).performClick()
        rule.waitUntil(TIMEOUT_MILLIS) { statuses()[1] == SetStatus.Known.SKIPPED }
        // Set 1 goes too, so that the fly is current.
        rule.onNodeWithText(string(R.string.workout_set_done)).performClick()
        rule.waitUntil(TIMEOUT_MILLIS) { statuses()[0] == SetStatus.Known.COMPLETED }

        rule.onNodeWithText("Barbell Bench press").performClick()
        rule.onNodeWithText(string(R.string.workout_reopen)).performClick()

        rule.waitUntil(TIMEOUT_MILLIS) { statuses()[1] == SetStatus.Known.PENDING }
        assertThat(currentExercise()).isEqualTo("press")
        rule.onNode(hasText("Set 2") and hasContentDescription(string(R.string.workout_status_current))).assertExists()
    }

    @Test
    @Config(qualifiers = "h1100dp")
    fun aPendingExerciseIsDoneNowFromItsRow() {
        workouts.startStrength()
        startPushFromPlan()

        rule.onNodeWithText("Dumbbell Chest fly").performClick()
        rule.onNodeWithText(string(R.string.workout_do_now)).performClick()

        rule.waitUntil(TIMEOUT_MILLIS) { exerciseIds() == listOf("fly", "press") }
        assertThat(currentExercise()).isEqualTo("fly")
    }

    @Test
    @Config(qualifiers = "h1100dp")
    fun replaceAndAddChooseTheExerciseWithItsEquipmentInThePicker() {
        workouts.startStrength()
        data.addChestExercise("pullover", "Own pullover", equipment = "cable")
        startPushFromPlan()

        rule.onNodeWithText(string(R.string.workout_change)).performClick()
        rule.onNodeWithText(string(R.string.workout_replace)).performClick()
        pick("Cable Own pullover")

        awaitStored { exerciseIds() == listOf("pullover", "fly") }
        awaitText("Barbell Bench press replaced")

        rule.onNodeWithTag(WORKOUT_CONTENT_TAG).performScrollToNode(hasText(string(R.string.workout_add_exercise)))
        rule.onNodeWithText(string(R.string.workout_add_exercise)).performClick()
        pick("Barbell Bench press")

        awaitStored { exerciseIds() == listOf("pullover", "fly", "press") }
        assertThat(
            workouts.store.workout.value
                ?.exercises
                ?.last()
                ?.sets
                ?.size,
        ).isEqualTo(3)
    }

    private fun pick(name: String) {
        awaitText(string(R.string.exercise_picker_title))
        rule.onNode(hasSetTextAction() and hasText(string(R.string.exercise_search_label))).performTextReplacement(name)
        val row = hasContentDescription(name) and hasClickAction() and hasAnyAncestor(isDialog())
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodes(row)[0].performClick()
    }

    private fun exerciseIds() =
        workouts.store.workout.value
            ?.exercises
            ?.map { it.exerciseId }

    private fun currentExercise() =
        workouts.store.workout.value
            ?.let(CurrentRules::currentExercise)
            ?.exerciseId

    private fun startPushFromPlan() {
        showPlan()
        val session = string(R.string.calendar_session_heading, "Strength", "Push")
        awaitText(session)
        rule.onNodeWithText(session).performClick()
        awaitText(string(R.string.program_start))
        rule.onNodeWithText(string(R.string.program_start)).performClick()
        awaitWorkoutScreen()
        awaitExercise("Barbell Bench press")
    }

    /** A quick workout with one added exercise of [sets] sets and no targets. */
    private fun startQuickWithSets(sets: Int) {
        showPlan()
        rule.navigationItem(R.string.home_title).performClick()
        awaitText(string(R.string.workout_start_empty))
        rule.onNodeWithText(string(R.string.workout_start_empty)).performScrollTo().performClick()
        awaitText(string(R.string.workout_no_exercises))
        rule.runOnIdle {
            workouts.store.apply(
                AddExercise(
                    WorkoutExercise(
                        id = "added",
                        position = 0,
                        exerciseId = "press",
                        optionId = "press-option",
                        plannedOptionId = null,
                        blockId = null,
                        trackingType = TrackingType.Known.REPS_WEIGHT,
                        convention = WeightConvention.Known.TOTAL_INCL_BAR,
                        sets = List(sets) { WorkoutSet("added-$it", it, SetKind.Known.WORKING) },
                    ),
                ),
            )
        }
        awaitExercise("Barbell Bench press")
    }

    private fun startFromHome() {
        data.seed()
        data.addChestExercise("press", "Bench press")
        startQuickWithSets(8)
    }

    private fun storedSets() =
        workouts.store.workout.value
            ?.exercises
            ?.flatMap { it.sets }
            .orEmpty()

    private fun statuses() = storedSets().map { it.status }

    private fun isEnabled(text: String) =
        rule
            .onNodeWithText(text)
            .fetchSemanticsNode()
            .config
            .contains(SemanticsProperties.Disabled)
            .not()

    private inline fun <reified T : Any> awaitDestination() =
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.waitForIdle()
            navController.currentDestination?.hasRoute<T>() == true
        }

    private fun awaitTag(tag: String) =
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

    private fun awaitText(text: String) =
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    /** For what is stored after a read, which reading the store alone does not wait for. */
    private fun awaitStored(condition: () -> Boolean) =
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.waitForIdle()
            condition()
        }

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
            backDispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            navController = rememberNavController()
            DenzTheme {
                ProvideRegionalSettings {
                    val regional = LocalRegionalSettings.current
                    CompositionLocalProvider(
                        LocalRegionalSettings provides regional.copy(datePattern = "EEEE, d MMMM yyyy"),
                    ) {
                        ProvideWorkoutUndo(closed) {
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
                                logDetailViewModelProvider = { logDetailViewModel(it) },
                                exercisePickerViewModelProvider = { pickerViewModel() },
                            )
                        }
                    }
                }
            }
        }
        rule.runOnIdle { navController.navigate(PlanGraph) }
    }

    @Composable
    private fun pickerViewModel(): ExercisePickerViewModel =
        viewModel {
            ExercisePickerViewModel(
                data.exerciseRepository,
                data.queue,
                createSavedStateHandle(),
                Dispatchers.Default,
                data.defaultContent,
            )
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
                closed,
                UndoWindow(ApplicationProvider.getApplicationContext<Context>()),
                data.exerciseRepository,
                data.programRepository,
                WorkoutGymReader(data.gymRepository, GymWeights(data.database, data.preferences, Dispatchers.Default)),
                HistoryReader(data.database, Dispatchers.Default),
                workouts.recovery(dispatcher = Dispatchers.Default),
                data.ids,
                Dispatchers.Default,
            )
        }
    }

    @Composable
    private fun logDetailViewModel(entry: NavBackStackEntry): LogDetailViewModel {
        val destination = entry.toRoute<LogDetailRoute>()
        return viewModel(entry) {
            LogDetailViewModel(
                SavedStateHandle(mapOf("workoutId" to destination.workoutId)),
                workouts.store,
                WorkoutRepository(data.database),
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
