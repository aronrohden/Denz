package dk.rohden.denz.workout.ui

import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import assertk.assertThat
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.isEmpty
import assertk.assertions.isNotEmpty
import dk.rohden.denz.R
import dk.rohden.denz.domain.workout.AddExercise
import dk.rohden.denz.navigation.PlanRoute
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.testing.restEntry
import dk.rohden.denz.testing.string
import org.junit.After
import org.junit.Test
import java.time.Duration

private const val APP = "dk.rohden.denz."
private const val PANEL_FILE = "(RestPanel.kt:"
private const val ANNOUNCER = "dk.rohden.denz.workout.ui.RestAnnouncer"
private const val PANEL_SLOT = "dk.rohden.denz.workout.ui.RestPanelSlot "
private const val BAR_SLOT = "dk.rohden.denz.workout.ui.RestSlot "
private const val ELAPSED_TIME = "dk.rohden.denz.workout.ui.ElapsedTime "
private const val TICKS = 3

/** A passing second of a rest redraws the rest panel or the countdown of the mini bar, and nothing around them. */
@OptIn(InternalComposeTracingApi::class)
internal class RestRecompositionTest : WorkoutFlowBase() {
    private var tracing = false
    private val composed = mutableListOf<String>()

    @After
    fun stopTracing() {
        tracing = false
    }

    private fun trace() {
        Composer.setTracer(
            object : CompositionTracer {
                override fun traceEventStart(
                    key: Int,
                    dirty1: Int,
                    dirty2: Int,
                    info: String,
                ) {
                    if (info.startsWith(APP)) composed += info
                }

                override fun traceEventEnd() = Unit

                override fun isTraceInProgress() = tracing
            },
        )
        tracing = true
    }

    private fun startResting() {
        data.seed()
        data.addChestExercise("press", "Bench press")
        showPlan()
        rule.navigationItem(R.string.home_title).performClick()
        awaitText(string(R.string.workout_start_empty))
        rule.onNodeWithText(string(R.string.workout_start_empty)).performScrollTo().performClick()
        awaitText(string(R.string.workout_no_exercises))
        rule.runOnIdle { workouts.store.apply(AddExercise(restEntry("press", 90.0, 90.0, 90.0))) }
        awaitExercise("Barbell Bench press")
        awaitStored { workouts.restInfo.info.value.size == 1 }
        awaitText(string(R.string.workout_first_time))
        rule.onNodeWithText(string(R.string.workout_set_done)).performClick()
        awaitTag(REST_PANEL_TAG)
        awaitText(string(R.string.action_undo))
        awaitShown("Next: ", substring = true)
        data.awaitWrites()
        rule.waitForIdle()
    }

    private fun tick() {
        clock.advance(Duration.ofSeconds(1))
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
    }

    @Test
    fun aPassingSecondRedrawsOnlyTheRestPanel() {
        startResting()
        tick()

        trace()
        repeat(TICKS) { tick() }
        tracing = false

        rule.onNodeWithText("1:26", useUnmergedTree = true).assertExists()
        assertThat(composed).isNotEmpty()
        assertThat(
            composed.filterNot {
                PANEL_FILE in it && !it.startsWith(ANNOUNCER) && !it.startsWith(PANEL_SLOT)
            },
        ).isEmpty()
    }

    @Test
    fun aPassingSecondRedrawsOnlyTheCountdownAndTheElapsedTimeOfTheMiniBar() {
        startResting()
        rule.runOnIdle { navController.navigate(PlanRoute) }
        awaitTag(MINI_WORKOUT_BAR_TAG)
        awaitText("Rest 1:30")
        awaitShown(string(R.string.workout_mini_progress, "Barbell Bench press", 2, 3))
        tick()

        trace()
        repeat(TICKS) { tick() }
        tracing = false

        rule.onNodeWithText("Rest 1:26", substring = true, useUnmergedTree = true).assertExists()
        // The countdown asks for its seconds, and the elapsed time keeps its own.
        assertThat(
            composed
                .filterNot { it.startsWith("dk.rohden.denz.workout.ui.secondsLeft ") }
                .map { it.substringBefore('(') }
                .distinct(),
        ).containsExactlyInAnyOrder(BAR_SLOT, ELAPSED_TIME)
    }
}
