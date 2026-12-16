package dk.rohden.denz.navigation

import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import dk.rohden.denz.R
import dk.rohden.denz.testing.screenTitle
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * What Compose derives from the system "Remove animations" setting. The test rule has no window
 * recomposer that reads the setting, so the resulting scale is supplied directly.
 */
private object AnimationsRemoved : MotionDurationScale {
    override val scaleFactor = 0f
}

@RunWith(RobolectricTestRunner::class)
class AnimationsRemovedTest {
    @get:Rule
    val rule = createComposeRule(effectContext = AnimationsRemoved)

    @Test
    fun screensChangeWithoutAnimationWhenSystemAnimationsAreRemoved() {
        rule.mainClock.autoAdvance = false
        rule.showApp()
        rule.mainClock.advanceTimeBy(1_000L)

        rule.navigationItem(R.string.profile_title).performClick()
        repeat(FRAMES_FOR_A_TRANSITION_TO_START_AND_FINISH) { rule.mainClock.advanceTimeByFrame() }
        rule.screenTitle(R.string.home_title).assertDoesNotExist()
        rule.screenTitle(R.string.profile_title).assertIsDisplayed()

        rule.onNodeWithContentDescription(string(R.string.action_settings)).performClick()
        repeat(FRAMES_FOR_A_TRANSITION_TO_START_AND_FINISH) { rule.mainClock.advanceTimeByFrame() }
        rule.screenTitle(R.string.profile_title).assertDoesNotExist()
        rule.screenTitle(R.string.settings_title).assertIsDisplayed()
    }
}

private const val FRAMES_FOR_A_TRANSITION_TO_START_AND_FINISH = 3
