package dk.rohden.denz.navigation

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.IntRect
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThan
import assertk.assertions.isLessThan
import dk.rohden.denz.R
import dk.rohden.denz.testing.AppHandles
import dk.rohden.denz.testing.inkStrength
import dk.rohden.denz.testing.screenTitle
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
class ScreenTransitionTest {
    @get:Rule
    val rule = createComposeRule()

    private fun titleLeft(
        @StringRes title: Int,
    ): Float =
        rule
            .screenTitle(title)
            .fetchSemanticsNode()
            .boundsInRoot.left

    private fun settle() = rule.mainClock.advanceTimeBy(SETTLE_MILLIS)

    private fun showProfileWithPausedClock(): AppHandles {
        rule.mainClock.autoAdvance = false
        val app = rule.showApp()
        rule.navigationItem(R.string.profile_title).performClick()
        settle()
        return app
    }

    private fun assertIncomingTitleFadesIn(
        @StringRes outgoing: Int,
        @StringRes incoming: Int,
        navigate: () -> Unit,
    ) {
        val (duringFade, settled) = incomingTitleInk(outgoing, incoming, FRAMES_INTO_FADE, navigate)

        assertThat(duringFade).isLessThan(settled)
    }

    private fun incomingTitleInk(
        @StringRes outgoing: Int,
        @StringRes incoming: Int,
        framesIntoTransition: Int,
        navigate: () -> Unit,
    ): Pair<Int, Int> {
        val outgoingTitleRight =
            rule
                .screenTitle(outgoing)
                .fetchSemanticsNode()
                .boundsInRoot.right

        navigate()
        repeat(framesIntoTransition) { rule.mainClock.advanceTimeByFrame() }
        val during = rule.onRoot().captureToImage().toPixelMap()
        settle()
        val settled = rule.onRoot().captureToImage().toPixelMap()

        val incomingTitle = rule.screenTitle(incoming).fetchSemanticsNode().boundsInRoot
        val clearOfOutgoingTitle =
            IntRect(
                outgoingTitleRight.roundToInt(),
                incomingTitle.top.roundToInt(),
                incomingTitle.right.roundToInt(),
                incomingTitle.bottom.roundToInt(),
            )
        return during.inkStrength(clearOfOutgoingTitle) to settled.inkStrength(clearOfOutgoingTitle)
    }

    @Test
    fun settingsEntersFromProfileWithASlideThatFinishesWithinTheTransitionLimit() {
        showProfileWithPausedClock()

        rule.onNodeWithContentDescription(string(R.string.action_settings)).performClick()
        rule.mainClock.advanceTimeBy(MID_TRANSITION_MILLIS)
        rule.screenTitle(R.string.profile_title).assertIsDisplayed()
        val duringSlide = titleLeft(R.string.settings_title)
        rule.mainClock.advanceTimeBy(TRANSITION_LIMIT_MILLIS - MID_TRANSITION_MILLIS)

        rule.screenTitle(R.string.profile_title).assertDoesNotExist()
        val atLimit = titleLeft(R.string.settings_title)
        settle()
        assertThat(atLimit).isEqualTo(titleLeft(R.string.settings_title))
        assertThat(duringSlide).isGreaterThan(atLimit)
    }

    @Test
    fun settingsFadesInInsteadOfAppearingOpaque() {
        showProfileWithPausedClock()

        assertIncomingTitleFadesIn(R.string.profile_title, R.string.settings_title) {
            rule.onNodeWithContentDescription(string(R.string.action_settings)).performClick()
        }
    }

    @Test
    fun switchingTopLevelDestinationFadesWithoutSlidingAndFinishesWithinTheTransitionLimit() {
        rule.mainClock.autoAdvance = false
        rule.showApp()
        settle()
        val homeLeftBefore = titleLeft(R.string.home_title)

        rule.navigationItem(R.string.profile_title).performClick()
        rule.mainClock.advanceTimeBy(MID_TRANSITION_MILLIS)
        val homeLeftDuring = titleLeft(R.string.home_title)
        val profileLeftDuring = titleLeft(R.string.profile_title)
        rule.mainClock.advanceTimeBy(TRANSITION_LIMIT_MILLIS - MID_TRANSITION_MILLIS)

        rule.screenTitle(R.string.home_title).assertDoesNotExist()
        val profileLeftAtLimit = titleLeft(R.string.profile_title)
        assertThat(homeLeftDuring).isEqualTo(homeLeftBefore)
        assertThat(profileLeftDuring).isEqualTo(profileLeftAtLimit)
    }

    @Test
    fun backFromSettingsSlidesItOutTowardsTheEndAndFinishesWithinTheTransitionLimit() {
        val app = showProfileWithPausedClock()
        rule.onNodeWithContentDescription(string(R.string.action_settings)).performClick()
        settle()
        val settingsAtRest = titleLeft(R.string.settings_title)

        rule.runOnIdle { app.backDispatcher.onBackPressed() }
        rule.mainClock.advanceTimeBy(MID_TRANSITION_MILLIS)
        val settingsDuring = titleLeft(R.string.settings_title)
        val profileDuring = titleLeft(R.string.profile_title)
        rule.mainClock.advanceTimeBy(TRANSITION_LIMIT_MILLIS - MID_TRANSITION_MILLIS)

        rule.screenTitle(R.string.settings_title).assertDoesNotExist()
        val profileAtLimit = titleLeft(R.string.profile_title)
        settle()
        assertThat(profileAtLimit).isEqualTo(titleLeft(R.string.profile_title))
        assertThat(settingsDuring).isGreaterThan(settingsAtRest)
        assertThat(profileDuring).isLessThan(profileAtLimit)
    }

    @Test
    fun switchingTopLevelDestinationFadesTheNewScreenIn() {
        rule.mainClock.autoAdvance = false
        rule.showApp()
        settle()

        assertIncomingTitleFadesIn(R.string.home_title, R.string.profile_title) {
            rule.navigationItem(R.string.profile_title).performClick()
        }
    }

    @Test
    fun topLevelSwitchFadesThroughWithTheNewScreenWaitingForTheOldOneToFadeOut() {
        rule.mainClock.autoAdvance = false
        rule.showApp()
        settle()

        val (justAfterTap, _) =
            incomingTitleInk(R.string.home_title, R.string.profile_title, FRAMES_INTO_FADE_OUT) {
                rule.navigationItem(R.string.profile_title).performClick()
            }

        assertThat(justAfterTap).isEqualTo(0)
    }
}

private const val SETTLE_MILLIS = 1_000L
private const val FRAMES_INTO_FADE = 3
private const val FRAMES_INTO_FADE_OUT = 4
private const val MID_TRANSITION_MILLIS = 100L
private const val TRANSITION_LIMIT_MILLIS = 300L
