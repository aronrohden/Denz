package dk.rohden.denz.workout.ui

import android.os.Looper
import androidx.activity.BackEventCompat
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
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
import androidx.navigation.toRoute
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isTrue
import dk.rohden.denz.R
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.navigation.SessionPreviewDestination
import dk.rohden.denz.navigation.WorkoutSummaryRoute
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.sessionRow
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Duration
import java.time.LocalDate

private const val TIMEOUT_MILLIS = 5_000L
private const val ELAPSED_AT_START = "00:00"

/** From the calendar and Home into a workout and back, over real storage. */
internal class WorkoutFlowTest : WorkoutFlowBase() {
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
        // The plan's targets: two sets of the press and, once it is current, one of the fly.
        val target = hasText("8 reps · 132.28 lb", substring = true)
        rule.onAllNodes(target).assertCountEquals(2)
        openList()
        listRow("Dumbbell Chest fly").performClick()
        rule.waitUntil(TIMEOUT_MILLIS) { currentExercise() == "fly" }
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodes(target).fetchSemanticsNodes().size == 1 }
        openList()
        listRow("Barbell Bench press").performClick()
        rule.waitUntil(TIMEOUT_MILLIS) { currentExercise() == "press" }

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
    @Config(qualifiers = "h800dp")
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
    @Config(qualifiers = "h800dp")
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
    fun whenNothingIsPendingFinishWorkoutCompletesItAndTheLogBehindItsSummaryCanUndoIt() {
        workouts.startStrength()
        startPushFromPlan()
        repeat(3) { done ->
            rule.onNodeWithText(string(R.string.workout_set_done)).performClick()
            rule.waitUntil(TIMEOUT_MILLIS) { statuses().count { it == SetStatus.Known.COMPLETED } == done + 1 }
        }
        val id = checkNotNull(workouts.store.workout.value).id

        awaitText(string(R.string.workout_finish_workout))
        rule.onNodeWithText(string(R.string.workout_finish_workout)).performClick()

        openLogFromSummary()
        rule.waitUntil(TIMEOUT_MILLIS) { workouts.stored(id)?.log?.state == "completed" }
        awaitExercise("Barbell Bench press")
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasContentDescription("Dumbbell Chest fly"))
        awaitExercise("Dumbbell Chest fly")
        awaitText("Push finished")

        rule.onNodeWithText(string(R.string.action_undo)).performClick()

        awaitWorkoutScreen()
        awaitText(string(R.string.workout_finish_workout))
        rule.waitUntil(TIMEOUT_MILLIS) { workouts.stored(id)?.log?.state == "active" }
    }

    @Test
    fun finishingEarlySkipsThePendingSetsAndBackFromTheLogAndTheSummaryReturnsToTheCalendar() {
        workouts.startStrength()
        startPushFromPlan()
        val id = checkNotNull(workouts.store.workout.value).id

        rule.onNodeWithContentDescription(string(R.string.workout_finish)).performClick()

        openLogFromSummary()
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
        awaitDestination<WorkoutSummaryRoute>()
        rule.onNodeWithText(string(R.string.action_done)).performClick()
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

        openList()
        listRow("Barbell Bench press").performClick()
        rule.onNodeWithText(string(R.string.workout_reopen)).performClick()

        rule.waitUntil(TIMEOUT_MILLIS) { statuses()[1] == SetStatus.Known.PENDING }
        assertThat(currentExercise()).isEqualTo("press")
        rule.onNode(hasText("Set 2") and hasContentDescription(string(R.string.workout_status_current))).assertExists()
    }

    @Test
    @Config(qualifiers = "h1100dp")
    fun aPendingExerciseIsDoneNowFromItsRowInTheList() {
        workouts.startStrength()
        startPushFromPlan()

        openList()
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
}
