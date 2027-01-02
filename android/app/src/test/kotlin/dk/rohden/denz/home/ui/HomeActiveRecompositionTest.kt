package dk.rohden.denz.home.ui

import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import assertk.assertThat
import assertk.assertions.containsExactlyInAnyOrder
import dk.rohden.denz.R
import dk.rohden.denz.domain.workout.AddExercise
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.testing.restEntry
import dk.rohden.denz.testing.string
import dk.rohden.denz.workout.ui.WorkoutFlowBase
import org.junit.After
import org.junit.Test
import java.time.Duration

private const val HOME = "dk.rohden.denz.home."
private const val TICKS = 3

/** A passing second redraws the elapsed time and the rest countdown of the card, and nothing else of Home. */
@OptIn(InternalComposeTracingApi::class)
internal class HomeActiveRecompositionTest : WorkoutFlowBase() {
    private var tracing = false
    private val composed = mutableListOf<String>()

    @After
    fun stopTracing() {
        tracing = false
    }

    @Test
    fun aPassingSecondRedrawsOnlyTheElapsedTimeAndTheRestCountdown() {
        data.seed()
        data.addChestExercise("press", "Bench press")
        showPlan()
        rule.navigationItem(R.string.home_title).performClick()
        awaitText(string(R.string.workout_start_empty))
        rule.onNodeWithText(string(R.string.workout_start_empty)).performClick()
        awaitText(string(R.string.workout_no_exercises))
        rule.runOnIdle { workouts.store.apply(AddExercise(restEntry("press", 90.0, 90.0))) }
        awaitExercise("Barbell Bench press")
        awaitStored { workouts.restInfo.info.value.size == 1 }
        awaitText(string(R.string.workout_first_time))
        rule.onNodeWithText(string(R.string.workout_set_done)).performClick()
        awaitStored { workouts.rest.state.value != null }
        rule.onNodeWithContentDescription(string(R.string.workout_minimise)).performClick()
        awaitTag(ACTIVE_WORKOUT_CARD_TAG)
        awaitShown(string(R.string.home_active_set, "Barbell Bench press", 2, 2))
        data.awaitWrites()
        tick()

        trace()
        repeat(TICKS) { tick() }
        tracing = false

        // The helper that both ask for their seconds is traced too.
        assertThat(
            composed
                .filterNot { it.startsWith("${HOME}ui.everySecond ") }
                .map { it.substringBefore(" (").substringAfterLast('.') }
                .distinct(),
        ).containsExactlyInAnyOrder("ElapsedText", "RestCountdown")
    }

    private fun tick() {
        clock.advance(Duration.ofSeconds(1))
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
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
                    if (info.startsWith(HOME)) composed += info
                }

                override fun traceEventEnd() = Unit

                override fun isTraceInProgress() = tracing
            },
        )
        tracing = true
    }
}
