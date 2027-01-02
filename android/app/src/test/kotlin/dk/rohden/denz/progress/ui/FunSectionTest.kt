package dk.rohden.denz.progress.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import assertk.assertThat
import assertk.assertions.containsExactly
import dk.rohden.denz.R
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.screenshot.MatrixHost
import dk.rohden.denz.testing.funModel
import dk.rohden.denz.testing.funState
import dk.rohden.denz.testing.hundredTonnes
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

private const val CARD = "You've lifted 100 t in total"

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h891dp")
class FunSectionTest {
    @get:Rule
    val rule = createComposeRule()

    private val dismissed = mutableListOf<MilestoneCardModel>()
    private var state by mutableStateOf(funState())

    private fun show(model: FunModel) {
        state = funState(model)
        rule.setContent {
            MatrixHost {
                ProgressView(state, PaddingValues(), {}, onDismissMilestone = { dismissed += it })
            }
        }
    }

    private fun scrollTo(text: String) =
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text, substring = true))

    private fun period(name: Int) = rule.onNode(hasText(string(name)))

    @Test
    fun eachPeriodShowsItsVolumeWithAComparison() {
        show(funModel())

        rule.onNodeWithText(string(R.string.progress_fun)).assertIsDisplayed()
        period(R.string.progress_fun_week).assertTextContains("19,200 kg")
        period(R.string.progress_fun_month).assertTextContains("48,000 kg")
        scrollTo(string(R.string.progress_fun_all_time))
        period(R.string.progress_fun_all_time).assertTextContains("152,000 kg")
        period(R.string.progress_fun_all_time).assert(
            SemanticsMatcher("has a comparison") { node ->
                node.config[SemanticsProperties.Text].any { it.text.startsWith("≈ ") }
            },
        )
    }

    @Test
    fun distanceIsLeftOutWhenNothingWasEverCovered() {
        show(funModel())

        rule.onNode(hasText(" km", substring = true)).assertDoesNotExist()
        rule.onNode(hasText(string(R.string.progress_milestones_distance))).assertDoesNotExist()
    }

    @Test
    fun distancesAreShownWithTheirComparisons() {
        show(funModel(distances = listOf(0.0, 5_200.0, 120_000.0)))

        period(R.string.progress_fun_month).assertTextContains("5.2 km")
        scrollTo(string(R.string.progress_fun_all_time))
        period(R.string.progress_fun_all_time).assertTextContains("120 km")
        scrollTo(string(R.string.progress_milestones_distance))
        period(R.string.progress_milestones_distance).assertTextContains("Last reached: 100 km")
    }

    @Test
    fun poundsAndMilesAreShownWithTheSameComparisons() {
        val distances = listOf(0.0, 0.0, 100_000.0)
        val metric = funModel(distances = distances)
        val imperial = funModel(distances = distances, units = UnitDefaults(WeightUnit.LB, DistanceUnit.MI))
        assertThat(imperial.periods).containsExactly(*metric.periods.toTypedArray())
        show(imperial)

        period(R.string.progress_fun_week).assertTextContains("42,329 lb")
        scrollTo(string(R.string.progress_fun_all_time))
        period(R.string.progress_fun_all_time).assertTextContains("62.1 mi")
        scrollTo(string(R.string.progress_milestones_volume))
        period(R.string.progress_milestones_volume).assertTextContains("Last reached: 220,462 lb")
    }

    @Test
    fun repsWithoutAKnownBodyweightAreNoted() {
        show(funModel(uncounted = 45))

        period(R.string.progress_fun_week).assertTextContains("+ 45 bodyweight reps not counted")
    }

    @Test
    fun theLastReachedAndTheNextMilestoneAreShownWithoutACelebration() {
        show(funModel(volumes = listOf(0.0, 0.0, 300_000.0)))

        scrollTo(string(R.string.progress_milestones_volume))
        val milestones = period(R.string.progress_milestones_volume)
        milestones.assertTextContains("Last reached: 250 t")
        milestones.assertTextContains("Next: 500 t, 200 t to go")
        rule.onNode(hasText("You've", substring = true)).assertDoesNotExist()
    }

    @Test
    fun aCelebrationIsAnnouncedPolitelyAndDismissed() {
        show(funModel(celebrations = listOf(hundredTonnes())))

        rule
            .onNodeWithText(CARD)
            .assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        rule.onNodeWithText(string(R.string.progress_milestone_dismiss)).performClick()

        assertThat(dismissed).containsExactly(hundredTonnes())
    }

    @Test
    fun everythingIsReachableAtTwiceTheFontSize() {
        RuntimeEnvironment.setFontScale(2f)
        show(funModel(distances = listOf(1.0, 5_200.0, 120_000.0), celebrations = listOf(hundredTonnes())))

        listOf(
            CARD,
            string(R.string.progress_milestone_dismiss),
            string(R.string.progress_fun_all_time),
            string(R.string.progress_milestones_distance),
        ).forEach {
            scrollTo(it)
            rule.onNode(hasText(it, substring = true)).assertIsDisplayed()
        }
    }
}
