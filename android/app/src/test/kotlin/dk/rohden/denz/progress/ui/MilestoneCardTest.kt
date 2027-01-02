package dk.rohden.denz.progress.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import dk.rohden.denz.screenshot.MatrixHost
import dk.rohden.denz.testing.METRIC
import dk.rohden.denz.testing.hundredTonnes
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val FRAMES_TO_GET_UNDER_WAY = 3
private const val AT_MOST_MILLIS = 600L

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS")
class MilestoneCardTest {
    @get:Rule
    val rule = createComposeRule()

    private var shown by mutableStateOf(false)

    @Test
    fun theCardGrowsInOnceAndBriefly() {
        rule.mainClock.autoAdvance = false
        rule.showCard { shown }
        rule.runOnUiThread { shown = true }
        rule.waitForIdle()
        repeat(FRAMES_TO_GET_UNDER_WAY) { rule.mainClock.advanceTimeByFrame() }
        val growing = rule.titleWidth()

        rule.mainClock.advanceTimeBy(AT_MOST_MILLIS)

        assertThat(growing).isLessThan(rule.titleWidth())
    }
}

internal fun ComposeContentTestRule.showCard(shown: () -> Boolean) =
    setContent {
        MatrixHost { if (shown()) MilestoneCard(hundredTonnes(), METRIC, onDismiss = {}) }
    }

internal fun ComposeContentTestRule.titleWidth() =
    onNodeWithText("You've lifted 100 t in total", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.width
