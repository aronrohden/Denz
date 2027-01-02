package dk.rohden.denz.progress.ui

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
import org.robolectric.annotation.Config

/** The scale that "Remove animations" gives; see `AnimationsRemovedTest`. */
private object RemovedAnimations : MotionDurationScale {
    override val scaleFactor = 0f
}

private const val FRAMES_TO_APPEAR = 2
private const val LONG_AFTER_MILLIS = 1_000L

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS")
class MilestoneCardWithoutAnimationsTest {
    @get:Rule
    val rule = createComposeRule(effectContext = RemovedAnimations)

    private var shown by mutableStateOf(false)

    @Test
    fun theCardAppearsAtOnceAtItsFullSize() {
        rule.mainClock.autoAdvance = false
        rule.showCard { shown }
        rule.runOnUiThread { shown = true }
        rule.waitForIdle()
        repeat(FRAMES_TO_APPEAR) { rule.mainClock.advanceTimeByFrame() }
        val first = rule.titleWidth()

        rule.mainClock.advanceTimeBy(LONG_AFTER_MILLIS)

        assertThat(first).isEqualTo(rule.titleWidth())
    }
}
