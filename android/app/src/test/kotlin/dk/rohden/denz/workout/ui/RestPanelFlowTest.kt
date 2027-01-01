package dk.rohden.denz.workout.ui

import android.os.Looper
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isGreaterThanOrEqualTo
import assertk.assertions.isNotEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.R
import dk.rohden.denz.domain.workout.AddExercise
import dk.rohden.denz.domain.workout.Jump
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SkipSet
import dk.rohden.denz.navigation.LogDetailRoute
import dk.rohden.denz.navigation.PlanRoute
import dk.rohden.denz.navigation.SettingsRoute
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.testing.forgetVibrations
import dk.rohden.denz.testing.restEntry
import dk.rohden.denz.testing.restWorkout
import dk.rohden.denz.testing.string
import dk.rohden.denz.testing.vibratedAsNotification
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

private const val TIMEOUT_MILLIS = 5_000L
private const val NEXT_SET_TWO = "Next: Barbell Bench press · Set 2 of 3 · 8 × 60 kg"

/** A rest on the workout screen and the mini bar, over real storage. */
internal class RestPanelFlowTest : WorkoutFlowBase() {
    private fun startResting() {
        data.seed()
        data.addChestExercise("press", "Bench press")
        data.addChestExercise("fly", "Chest fly", equipment = "dumbbell")
        data.useWeightUnit(dk.rohden.denz.domain.units.WeightUnit.KG)
        showPlan()
        rule.navigationItem(R.string.home_title).performClick()
        awaitText(string(R.string.workout_start_empty))
        rule.onNodeWithText(string(R.string.workout_start_empty)).performScrollTo().performClick()
        awaitText(string(R.string.workout_no_exercises))
        rule.runOnIdle {
            workouts.store.apply(AddExercise(restEntry("press", 90.0, 90.0, 90.0)))
            workouts.store.apply(AddExercise(restEntry("fly", 120.0, position = 1)))
        }
        awaitExercise("Barbell Bench press")
        awaitStored { workouts.restInfo.info.value.size == 2 }
    }

    private fun setDone() {
        rule.onNodeWithText(string(R.string.workout_set_done)).performClick()
        rule.waitForIdle()
    }

    private fun rest() {
        setDone()
        awaitTag(REST_PANEL_TAG)
        // The button is for the set after the logged one only once the panel names it.
        awaitShown("Next: ", substring = true)
    }

    private fun pass(seconds: Long) {
        clock.advance(Duration.ofSeconds(seconds))
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
    }

    /** Also runs out the controller's wait, which is on the main looper. */
    private fun runOut(seconds: Long) {
        clock.advance(Duration.ofSeconds(seconds))
        // The controller waits for the whole length on the looper, whose time pass does not move.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(90))
        rule.mainClock.advanceTimeBy(1_000)
        awaitNoPanel()
    }

    private fun awaitNoPanel() =
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodesWithTag(REST_PANEL_TAG).fetchSemanticsNodes().isEmpty() }

    private fun panel() = rule.onNodeWithTag(REST_PANEL_TAG)

    private fun filled() =
        rule
            .onNodeWithTag(REST_RING_TAG, useUnmergedTree = true)
            .fetchSemanticsNode()
            .config[RestRingFraction]

    private fun text(text: String) = awaitShown(text)

    private fun announcement(): String {
        val polite = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        return rule
            .onAllNodes(polite, useUnmergedTree = true)
            .fetchSemanticsNodes()
            .mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.single() }
            .singleOrNull { it.startsWith("Rest") }
            .orEmpty()
    }

    private fun timer() = workouts.rest.state.value

    private fun statusesOfPress() = storedSets().take(3).map { it.status }

    @Test
    fun theRingShowsTheTimeLeftAndWhatComesNextWhileSetDoneStaysUsable() {
        startResting()

        rest()

        text("1:30").assertIsDisplayed()
        text(NEXT_SET_TWO).assertIsDisplayed()
        assertThat(filled()).isEqualTo(1f)

        pass(18)

        text("1:12").assertIsDisplayed()
        assertThat(filled()).isEqualTo(0.8f)
        rule.onNodeWithText(string(R.string.workout_set_done)).assertIsDisplayed()
        assertThat(isEnabled(string(R.string.workout_set_done))).isEqualTo(true)
    }

    @Test
    fun theNextLineFollowsAJumpAndTheTimerKeepsCounting() {
        startResting()
        rest()
        val running = timer()

        rule.runOnIdle { workouts.store.apply(Jump("fly-entry")) }

        rule.waitUntil(TIMEOUT_MILLIS) {
            rule
                .onAllNodes(
                    androidx.compose.ui.test
                        .hasText("Next: Dumbbell Chest fly", substring = true),
                    true,
                ).fetchSemanticsNodes()
                .isNotEmpty()
        }
        text("Next: Dumbbell Chest fly · Set 1 of 1 · 8 × 60 kg").assertIsDisplayed()
        assertThat(timer()).isEqualTo(running)
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun onATabletThePanelIsInTheCurrentExercisePaneAndTheListStaysUsable() {
        startResting()

        rest()

        val list = rule.onNodeWithTag(EXERCISE_LIST_TAG).assertIsDisplayed().getBoundsInRoot()
        val panel = panel().assertIsDisplayed().getBoundsInRoot()
        assertThat(panel.left).isGreaterThanOrEqualTo(list.right)
        listRow("Dumbbell Chest fly").performClick()
        rule.waitUntil(TIMEOUT_MILLIS) { currentExercise() == "fly" }
    }

    @Test
    fun skipClosesThePanelAndTheNextSetIsReady() {
        startResting()
        rest()
        pass(50)

        rule.onNodeWithText(string(R.string.workout_rest_skip)).performClick()

        awaitNoPanel()
        assertThat(timer()).isNull()
        assertThat(isEnabled(string(R.string.workout_set_done))).isEqualTo(true)
        assertThat(statusesOfPress())
            .isEqualTo(listOf(SetStatus.Known.COMPLETED, SetStatus.Known.PENDING, SetStatus.Known.PENDING))
    }

    @Test
    fun thirtySecondsMoreTwiceMakesTwentySecondsEighty() {
        startResting()
        rest()
        pass(70)
        text("0:20").assertIsDisplayed()

        repeat(2) { rule.onNodeWithText(string(R.string.workout_rest_extend)).performClick() }
        rule.waitForIdle()

        text("1:20").assertIsDisplayed()
    }

    @Test
    fun loggingDuringARestStartsTheRestOfTheNewSet() {
        startResting()
        rest()
        val first = timer()
        pass(60)

        setDone()

        rule.waitUntil(TIMEOUT_MILLIS) { timer()?.setId == "press-2" }
        assertThat(timer()).isNotEqualTo(first)
        text("1:30").assertIsDisplayed()
        assertThat(statusesOfPress()[1]).isEqualTo(SetStatus.Known.COMPLETED)
    }

    @Test
    fun aSkippedSetKeepsTheRestAndFinishingEndsIt() {
        startResting()
        rest()
        pass(40)

        rule.runOnIdle { workouts.store.apply(SkipSet(setOf("press-2"))) }
        rule.waitForIdle()
        text("0:50").assertIsDisplayed()

        rule.runOnIdle { closed.finish() }
        awaitNoPanel()

        assertThat(timer()).isNull()
        assertThat(rule.onAllNodesWithTag(REST_PANEL_TAG).fetchSemanticsNodes().size).isEqualTo(0)
    }

    @Test
    fun atZeroThePanelClosesByItselfAndTheNextSetIsInView() {
        startResting()
        rest()

        runOut(90)

        assertThat(timer()).isNull()
        awaitStored { vibratedAsNotification() }
        rule.onNodeWithText(string(R.string.workout_set_done)).assertIsDisplayed()
        text("Set 2").assertIsDisplayed()
        rule.onNodeWithText("60").assertIsDisplayed()
    }

    @Test
    fun reopeningTheWorkoutScreenDoesNotSignalARestAgain() {
        startResting()
        rest()
        runOut(90)
        awaitStored { vibratedAsNotification() }
        forgetVibrations()

        rule.runOnIdle { navController.navigate(PlanRoute) }
        awaitTag(MINI_WORKOUT_BAR_TAG)
        rule.onNodeWithTag(MINI_WORKOUT_BAR_TAG).performClick()
        awaitWorkoutScreen()
        pass(90)

        assertThat(vibratedAsNotification()).isFalse()
        rule.onNodeWithTag(REST_PANEL_TAG).assertDoesNotExist()
    }

    @Test
    fun theStartAndTheEndOfARestAreAnnouncedOnceAndNotTheSeconds() {
        startResting()
        val started = "Rest, 1 minute 30 seconds. Next: Barbell Bench press, set 2 of 3"

        rest()
        rule.waitUntil(TIMEOUT_MILLIS) { announcement() == started }

        pass(18)
        assertThat(announcement()).isEqualTo(started)
        panel().assertContentDescriptionEquals(
            "Rest, 1 minute 12 seconds left. Next: Barbell Bench press, set 2 of 3",
        )

        runOut(72)
        rule.waitUntil(TIMEOUT_MILLIS) { announcement() == "Rest over" }
    }

    @Test
    fun skipAndThirtySecondsMoreAreLabelledButtonsOfAtLeast48dp() {
        startResting()

        rest()

        listOf(R.string.workout_rest_skip, R.string.workout_rest_extend).forEach {
            rule.onNodeWithText(string(it)).assertHasClickAction().assertHeightIsAtLeast(48.dp)
        }
    }

    @Test
    @Config(qualifiers = "w891dp-h363dp", fontScale = 2f)
    fun atTwiceTheFontSizeOnItsSideTimeButtonsAndSetDoneAreWhollyVisible() {
        startResting()

        rest()

        assertWhollyVisible()
    }

    @Test
    @Config(fontScale = 2f)
    fun atTwiceTheFontSizeUprightTimeButtonsAndSetDoneAreWhollyVisible() {
        startResting()

        rest()

        assertWhollyVisible()
    }

    @Test
    @Config(fontScale = 2f)
    fun atTwiceTheFontSizeTheWrappedNextLineIsCentredUnderTheRing() {
        startResting()

        rest()

        val layouts = mutableListOf<TextLayoutResult>()
        rule
            .onNodeWithText("Next: ", substring = true, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertThat(layouts.single().lineCount).isGreaterThanOrEqualTo(2)
        assertThat(
            layouts
                .single()
                .layoutInput.style.textAlign,
        ).isEqualTo(TextAlign.Center)
    }

    private fun assertWhollyVisible() {
        listOf(
            "1:30",
            string(R.string.workout_rest_skip),
            string(R.string.workout_rest_extend),
            string(R.string.workout_set_done),
        ).forEach {
            val node = text(it).assertIsDisplayed().fetchSemanticsNode()
            assertThat(node.boundsInRoot.height, it).isEqualTo(node.size.height.toFloat())
            assertThat(node.boundsInRoot.width, it).isEqualTo(node.size.width.toFloat())
        }
    }

    @Test
    fun theMiniBarCountsDownOnPlanAndSettings() {
        startResting()
        rest()
        rule.runOnIdle { navController.navigate(PlanRoute) }
        pass(32)

        text("Rest 0:58").assertIsDisplayed()
        pass(1)
        text("Rest 0:57").assertIsDisplayed()

        rule.runOnIdle { navController.navigate(SettingsRoute) }
        rule.waitForIdle()
        text("Rest 0:57").assertIsDisplayed()

        assertThat(vibratedAsNotification()).isFalse()

        runOut(57)
        awaitStored { vibratedAsNotification() }
        rule.onNodeWithTag(MINI_WORKOUT_BAR_TAG).assertIsDisplayed()
        rule
            .onNode(
                androidx.compose.ui.test
                    .hasText("Rest ", substring = true),
                true,
            ).assertDoesNotExist()
    }

    @Test
    fun theMiniBarShowsNoCountdownWithoutARest() {
        startResting()

        rule.runOnIdle { navController.navigate(PlanRoute) }
        awaitTag(MINI_WORKOUT_BAR_TAG)

        rule
            .onNode(
                androidx.compose.ui.test
                    .hasText("Rest ", substring = true),
                true,
            ).assertDoesNotExist()
    }

    @Test
    fun aWorkoutOwnedByAnotherDeviceShowsNoRestTimerInItsLog() {
        data.seed()
        data.addChestExercise("press", "Bench press")
        val elsewhere = restWorkout("tablet", restEntry("press", 90.0, 90.0))
        workouts.await { workouts.writer.insert(elsewhere, workouts.writer.nextSequence()).await() }
        showPlan()

        rule.runOnIdle { navController.navigate(LogDetailRoute(elsewhere.id)) }
        awaitText(string(R.string.workout_continue_here))

        rule.onNodeWithTag(REST_PANEL_TAG).assertDoesNotExist()
        rule
            .onNode(
                androidx.compose.ui.test
                    .hasText("Rest ", substring = true),
                true,
            ).assertDoesNotExist()
        assertThat(timer()).isNull()
    }
}
