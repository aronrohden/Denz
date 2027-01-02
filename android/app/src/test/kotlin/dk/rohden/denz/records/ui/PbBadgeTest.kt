package dk.rohden.denz.records.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import assertk.assertions.isLessThanOrEqualTo
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.records.RecordType
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val BADGE = "New PB · Heaviest"
private const val FRAMES_TO_GET_UNDER_WAY = 3
private const val AT_MOST_MILLIS = 500L
private const val FRAME_MILLIS = 16L

/** How the badge moves while it celebrates, read from how wide its words are drawn. */
@RunWith(RobolectricTestRunner::class)
class PbBadgeTest {
    @get:Rule
    val rule = createComposeRule()

    private var celebrating by mutableStateOf(false)

    @Test
    fun theBadgeAnimatesOnceAndForAtMostHalfASecond() {
        rule.mainClock.autoAdvance = false
        rule.showBadge { celebrating }
        rule.mainClock.advanceTimeByFrame()
        val full = rule.badgeWidth()

        rule.runOnUiThread { celebrating = true }
        rule.waitForIdle()
        repeat(FRAMES_TO_GET_UNDER_WAY) { rule.mainClock.advanceTimeByFrame() }
        assertThat(rule.badgeWidth()).isLessThan(full)

        rule.mainClock.advanceTimeBy(AT_MOST_MILLIS)
        assertThat(rule.badgeWidth()).isEqualTo(full)
        val after = rule.mainClock.currentTime
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        // Nothing is left running that would move the clock on.
        assertThat(rule.mainClock.currentTime - after).isLessThanOrEqualTo(2 * FRAME_MILLIS)
        assertThat(rule.badgeWidth()).isEqualTo(full)
    }
}

internal fun ComposeContentTestRule.showBadge(celebrating: () -> Boolean) =
    setContent {
        DenzTheme {
            PbBadge(RecordType.HEAVIEST, WeightConvention.Known.TOTAL_INCL_BAR, celebrating())
        }
    }

internal fun ComposeContentTestRule.badgeWidth() =
    onNodeWithText(BADGE, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.width
