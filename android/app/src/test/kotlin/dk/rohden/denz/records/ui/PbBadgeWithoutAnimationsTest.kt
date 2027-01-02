package dk.rohden.denz.records.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.test.junit4.v2.createComposeRule
import assertk.assertThat
import assertk.assertions.isEqualTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The scale that "Remove animations" gives; see `AnimationsRemovedTest`. */
private object NoAnimations : MotionDurationScale {
    override val scaleFactor = 0f
}

private const val FRAMES_TO_APPEAR = 2

@RunWith(RobolectricTestRunner::class)
class PbBadgeWithoutAnimationsTest {
    @get:Rule
    val rule = createComposeRule(effectContext = NoAnimations)

    private var celebrating by mutableStateOf(false)

    @Test
    fun theBadgeAppearsAtOnceAtItsFullSize() {
        rule.mainClock.autoAdvance = false
        rule.showBadge { celebrating }
        rule.mainClock.advanceTimeByFrame()
        val full = rule.badgeWidth()

        rule.runOnUiThread { celebrating = true }
        rule.waitForIdle()
        repeat(FRAMES_TO_APPEAR) { rule.mainClock.advanceTimeByFrame() }

        assertThat(rule.badgeWidth()).isEqualTo(full)
    }
}
