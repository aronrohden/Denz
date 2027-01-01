package dk.rohden.denz.workout.ui

import android.os.Looper
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hasRoute
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThanOrEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.data.workout.toWorkout
import dk.rohden.denz.domain.workout.AutoFinish
import dk.rohden.denz.domain.workout.AutoFinishReason
import dk.rohden.denz.domain.workout.ExerciseStatus
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SkipSet
import dk.rohden.denz.navigation.ImportRoute
import dk.rohden.denz.navigation.LogDetailRoute
import dk.rohden.denz.navigation.SettingsRoute
import dk.rohden.denz.navigation.WorkoutRoute
import dk.rohden.denz.navigation.WorkoutSummaryRoute
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.testing.blockRow
import dk.rohden.denz.testing.setRow
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Duration

private const val TIMEOUT_MILLIS = 5_000L
private const val ELAPSED_AT_START = "00:00"

/** Moving around a running workout: the progress strip, the list and the mini workout bar. */
internal class WorkoutMovingFlowTest : WorkoutFlowBase() {
    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun completingTheLastSetOfAnExerciseShowsItCompletedAndMarksTheNext() {
        workouts.startStrength()
        startPushFromPlan()
        awaitSegment(0, ExerciseStatus.CURRENT)

        repeat(2) { done ->
            rule.onNodeWithText(string(R.string.workout_set_done)).performClick()
            rule.waitUntil(TIMEOUT_MILLIS) { statuses().count { it == SetStatus.Known.COMPLETED } == done + 1 }
        }

        awaitSegment(0, ExerciseStatus.COMPLETED)
        awaitSegment(1, ExerciseStatus.CURRENT)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun aJumpFromTheListMakesTheExerciseCurrentKeepsTheOrderAndClosesTheList() {
        startPushWithAThirdExercise()

        openList()
        listRow("Cable Curl").performClick()

        rule.waitUntil(TIMEOUT_MILLIS) { currentExercise() == "curl" }
        assertThat(exerciseIds()).isEqualTo(listOf("press", "fly", "curl"))
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodesWithTag(EXERCISE_LIST_TAG).fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithText(string(R.string.workout_set_done)).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun draggingAnExerciseReordersThisWorkoutOnlyAndKeepsTheCurrentOne() {
        startPushWithAThirdExercise()
        val id = checkNotNull(workouts.store.workout.value).id
        val planned = plannedOrder()
        openList()

        val flyRow = listRow("Dumbbell Chest fly").fetchSemanticsNode().boundsInRoot
        val handle = rule.onNodeWithContentDescription(string(R.string.program_reorder, "Cable Curl"))
        val from =
            handle
                .fetchSemanticsNode()
                .boundsInRoot.center.y
        handle.performTouchInput {
            swipe(center, Offset(center.x, center.y - (from - flyRow.top)), durationMillis = 1_000)
        }

        awaitStored { exerciseIds() == listOf("press", "curl", "fly") }
        awaitStored { storedOrder(id) == listOf("press", "curl", "fly") }
        assertThat(currentExercise()).isEqualTo("press")
        assertThat(plannedOrder()).isEqualTo(planned)
        rule.onNodeWithTag(EXERCISE_LIST_TAG).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun aFinishedExerciseShowsItsSetsInTheListWhereOneCanBeCorrected() {
        startPushWithThePressFinished()
        openList()

        listRow("Barbell Bench press").performClick()
        onList(hasText("Set 1")).performClick()
        onList(hasSetTextAction() and hasText("Reps")).performTextReplacement("7")
        // The pause in typing after which the value is stored.
        rule.runOnIdle { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300)) }

        awaitStored { storedSets().first().values.reps == 7 }
        onList(hasText("Set 2")).assertIsDisplayed()
        assertThat(storedSets().first().status).isEqualTo(SetStatus.Known.COMPLETED)
        assertThat(currentExercise()).isEqualTo("fly")
        rule.onNodeWithTag(EXERCISE_LIST_TAG).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun aSetAddedToAFinishedExerciseInTheListMakesItCurrentAndClosesTheList() {
        startPushWithThePressFinished()
        openList()
        listRow("Barbell Bench press").performClick()
        assertThat(currentExercise()).isEqualTo("fly")

        onList(hasText(string(R.string.workout_add_set))).performClick()

        rule.waitUntil(TIMEOUT_MILLIS) { currentExercise() == "press" }
        awaitStored { rule.onAllNodesWithTag(EXERCISE_LIST_TAG).fetchSemanticsNodes().isEmpty() }
        assertThat(statuses().take(3))
            .isEqualTo(listOf(SetStatus.Known.COMPLETED, SetStatus.Known.SKIPPED, SetStatus.Known.PENDING))
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun aSetReopenedInTheListMakesItsExerciseCurrentAndClosesTheList() {
        startPushWithThePressFinished()
        openList()
        listRow("Barbell Bench press").performClick()

        onList(hasText(string(R.string.workout_reopen))).performClick()

        rule.waitUntil(TIMEOUT_MILLIS) { currentExercise() == "press" }
        awaitStored { rule.onAllNodesWithTag(EXERCISE_LIST_TAG).fetchSemanticsNodes().isEmpty() }
        assertThat(statuses()[1]).isEqualTo(SetStatus.Known.PENDING)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun theMiniBarShowsOnTheImportScreen() {
        startFromHome()
        rule.onNodeWithContentDescription(string(R.string.workout_minimise)).performClick()
        awaitTag(MINI_WORKOUT_BAR_TAG)

        rule.runOnIdle { navController.navigate(ImportRoute()) }

        awaitDestination<ImportRoute>()
        awaitText(string(R.string.import_title))
        rule.onNodeWithTag(MINI_WORKOUT_BAR_TAG).assertIsDisplayed()
    }

    /** "Push" with the press done and skipped, so that the fly is current. */
    private fun startPushWithThePressFinished() {
        workouts.startStrength()
        startPushFromPlan()
        rule.onNodeWithText(string(R.string.workout_set_done)).performClick()
        rule.waitUntil(TIMEOUT_MILLIS) { statuses().first() == SetStatus.Known.COMPLETED }
        rule.runOnIdle { workouts.store.apply(SkipSet(setOf(storedSets()[1].id))) }
        rule.waitUntil(TIMEOUT_MILLIS) { currentExercise() == "fly" }
        awaitExercise("Dumbbell Chest fly")
    }

    private fun onList(matcher: SemanticsMatcher) =
        rule.onNode(matcher and hasAnyAncestor(hasTestTag(EXERCISE_LIST_TAG)))

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun backClosesTheListFirstAndTheWorkoutScreenStays() {
        workouts.startStrength()
        startPushFromPlan()
        openList()

        rule.runOnIdle { backDispatcher.onBackPressed() }

        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodesWithTag(EXERCISE_LIST_TAG).fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithText(string(R.string.workout_set_done)).assertIsDisplayed()
        assertThat(rule.runOnIdle { navController.currentDestination?.hasRoute<WorkoutRoute>() }).isEqualTo(true)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun theMiniBarShowsTheWorkoutOnEveryOtherScreenAndReturnsToIt() {
        workouts.startStrength()
        startPushFromPlan()
        rule.onNodeWithTag(MINI_WORKOUT_BAR_TAG).assertDoesNotExist()
        rule.onNodeWithText(string(R.string.workout_set_done)).performClick()
        rule.waitUntil(TIMEOUT_MILLIS) { statuses().first() == SetStatus.Known.COMPLETED }

        rule.onNodeWithContentDescription(string(R.string.workout_minimise)).performClick()

        // Plan, above the navigation bar.
        awaitMiniBar("Push", "Barbell Bench press 2/2")
        val bar = rule.onNodeWithTag(MINI_WORKOUT_BAR_TAG).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        val navigationTop = rule.navigationItem(R.string.plan_title).getBoundsInRoot().top
        assertThat(bar.getBoundsInRoot().bottom).isLessThanOrEqualTo(navigationTop)
        rule.onNode(hasTestTag(MINI_WORKOUT_BAR_TAG) and hasText(ELAPSED_AT_START)).assertExists()
        rule.navigationItem(R.string.home_title).performClick()
        awaitMiniBar("Push", "Barbell Bench press 2/2")
        rule.navigationItem(R.string.profile_title).performClick()
        awaitMiniBar("Push", "Barbell Bench press 2/2")
        rule.runOnIdle { navController.navigate(SettingsRoute) }
        awaitText(string(R.string.settings_title))
        awaitMiniBar("Push", "Barbell Bench press 2/2")

        rule.onNodeWithTag(MINI_WORKOUT_BAR_TAG).performClick()

        awaitWorkoutScreen()
        rule.onNodeWithTag(MINI_WORKOUT_BAR_TAG).assertDoesNotExist()
        awaitExercise("Barbell Bench press")
        val currentSet = hasText("Set 2") and hasContentDescription(string(R.string.workout_status_current))
        rule.onNodeWithTag(WORKOUT_CONTENT_TAG).performScrollToNode(currentSet)
        rule.onNode(currentSet).assertIsDisplayed()
        rule.runOnIdle { backDispatcher.onBackPressed() }
        awaitText(string(R.string.settings_title))
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun theMiniBarShowsOnTheLogOfAnEarlierWorkoutAndNowhereOnceTheActiveOneIsGone() {
        workouts.startStrength()
        startPushFromPlan()
        val finished = checkNotNull(workouts.store.workout.value).id
        rule.onNodeWithContentDescription(string(R.string.workout_finish)).performClick()
        awaitDestination<WorkoutSummaryRoute>()
        rule.onNodeWithTag(MINI_WORKOUT_BAR_TAG).assertDoesNotExist()
        rule.onNodeWithText(string(R.string.action_done)).performClick()

        rule.navigationItem(R.string.home_title).performClick()
        awaitText(string(R.string.workout_start_empty))
        rule.onNodeWithTag(MINI_WORKOUT_BAR_TAG).assertDoesNotExist()
        rule.onNodeWithText(string(R.string.workout_start_empty)).performScrollTo().performClick()
        awaitText(string(R.string.workout_no_exercises))
        rule.runOnIdle { navController.navigate(LogDetailRoute(finished)) }
        awaitDestination<LogDetailRoute>()
        awaitMiniBar(string(R.string.workout_quick_name))

        rule.runOnIdle { closed.discard() }

        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.waitForIdle()
            rule.onAllNodesWithTag(MINI_WORKOUT_BAR_TAG).fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun theMiniBarDisappearsWhenTheWorkoutIsFinishedOrAutoFinished() {
        showPlan()
        rule.navigationItem(R.string.home_title).performClick()
        listOf({ closed.finish() }, { autoFinish() }).forEach { end ->
            awaitText(string(R.string.workout_start_empty))
            rule.onNodeWithText(string(R.string.workout_start_empty)).performScrollTo().performClick()
            awaitText(string(R.string.workout_no_exercises))
            rule.onNodeWithContentDescription(string(R.string.workout_minimise)).performClick()
            awaitMiniBar(string(R.string.workout_quick_name))

            rule.runOnIdle { end() }

            rule.waitUntil(TIMEOUT_MILLIS) {
                rule.waitForIdle()
                rule.onAllNodesWithTag(MINI_WORKOUT_BAR_TAG).fetchSemanticsNodes().isEmpty()
            }
        }
    }

    private fun autoFinish() = workouts.store.apply(AutoFinish(data.clock.instant(), AutoFinishReason.Known.INACTIVITY))

    private fun startPushWithAThirdExercise() {
        workouts.startStrength()
        data.addChestExercise("curl", "Curl", equipment = "cable")
        data.insertBlocks(blockRow("curl-block", "strength", "push", "curl", position = 2))
        data.insertSets(setRow("curl-1", "strength", "curl-block"))
        startPushFromPlan()
        awaitSegment(2, ExerciseStatus.PENDING)
    }

    private fun plannedOrder() =
        workouts
            .first(data.programRepository.observeSession("push"))
            .let(::checkNotNull)
            .blocks
            .map { it.id }

    private fun storedOrder(id: String) =
        workouts
            .stored(id)
            ?.toWorkout()
            ?.exercises
            ?.map { it.exerciseId }

    private fun awaitSegment(
        index: Int,
        status: ExerciseStatus,
    ) = rule.waitUntil(TIMEOUT_MILLIS) {
        rule.waitForIdle()
        rule
            .onAllNodesWithTag("progress_segment_${index}_${status.name}", useUnmergedTree = true)
            .fetchSemanticsNodes()
            .isNotEmpty()
    }

    private fun awaitMiniBar(vararg texts: String) =
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.waitForIdle()
            val bar = texts.fold(hasTestTag(MINI_WORKOUT_BAR_TAG)) { matcher, text -> matcher and hasText(text) }
            rule.onAllNodes(bar).fetchSemanticsNodes().isNotEmpty()
        }
}
