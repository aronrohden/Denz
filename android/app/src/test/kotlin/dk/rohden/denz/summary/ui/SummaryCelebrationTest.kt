package dk.rohden.denz.summary.ui

import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import assertk.assertions.isLessThanOrEqualTo
import assertk.assertions.isNotEqualTo
import dk.rohden.denz.data.summary.SessionAchievement
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.records.RecordType
import dk.rohden.denz.domain.records.RecordValue
import dk.rohden.denz.records.ui.ShownRecord
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

private const val BADGE = "New PB · Heaviest"
private const val FRAMES_TO_GET_UNDER_WAY = 3
private const val FRAMES_TO_APPEAR = 2
private const val AT_MOST_MILLIS = 800L
private const val FRAME_MILLIS = 16L

private val victory =
    SummaryVictory(
        "press/barbell",
        "Press",
        WeightConvention.Known.TOTAL_INCL_BAR,
        listOf(SummaryRecord(ShownRecord(RecordType.HEAVIEST, RecordValue(85.0, 5), 0), RecordValue(80.0, 5))),
    )

private val finished =
    SummaryUiState(loaded = true, name = "Push", stats = SessionStats(anyCompleted = true), setDoneHaptics = true)

/** The summary as its view model drives it: the celebration is due until it has started. */
private class Summary {
    var state by mutableStateOf(finished)
    var started = 0
    lateinit var view: View

    fun show() {
        state = state.copy(victories = listOf(victory), celebrate = true)
    }

    fun haptic() = shadowOf(view).lastHapticFeedbackPerformed()

    fun content(): @Composable () -> Unit =
        {
            view = LocalView.current
            DenzTheme {
                ProvideRegionalSettings {
                    WorkoutSummaryScreen(
                        state,
                        SummaryCallbacks(
                            onCelebrated = {
                                started++
                                state = state.copy(celebrate = false)
                            },
                        ),
                    )
                }
            }
        }
}

private fun ComposeContentTestRule.badgeWidth() =
    onNodeWithText(BADGE, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.width

@RunWith(RobolectricTestRunner::class)
class SummaryCelebrationTest {
    @get:Rule
    val rule = createComposeRule()

    private val summary = Summary()

    private fun fullWidth(): Float {
        summary.state = finished.copy(victories = listOf(victory))
        rule.setContent(summary.content())
        return rule.badgeWidth()
    }

    @Test
    fun theVictoriesAnimateOnceForAtMost800MillisecondsWithOneHaptic() {
        val full = fullWidth()
        rule.mainClock.autoAdvance = false

        rule.runOnUiThread { summary.show() }
        rule.waitForIdle()
        repeat(FRAMES_TO_GET_UNDER_WAY) { rule.mainClock.advanceTimeByFrame() }

        assertThat(rule.badgeWidth()).isLessThan(full)
        assertThat(summary.haptic()).isEqualTo(HapticFeedbackConstants.CONFIRM)
        summary.view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        rule.mainClock.advanceTimeBy(AT_MOST_MILLIS)
        assertThat(rule.badgeWidth()).isEqualTo(full)
        val after = rule.mainClock.currentTime
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        // Nothing is left running that would move the clock on.
        assertThat(rule.mainClock.currentTime - after).isLessThanOrEqualTo(2 * FRAME_MILLIS)
        assertThat(summary.haptic()).isEqualTo(HapticFeedbackConstants.LONG_PRESS)
        assertThat(summary.started).isEqualTo(1)
    }

    @Test
    fun aRotationDoesNotCelebrateAgain() {
        val restoration = StateRestorationTester(rule)
        restoration.setContent(summary.content())
        rule.runOnUiThread { summary.show() }
        rule.waitForIdle()
        val full = rule.badgeWidth()
        summary.view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        rule.mainClock.autoAdvance = false

        restoration.emulateSavedInstanceStateRestore()
        repeat(FRAMES_TO_GET_UNDER_WAY) { rule.mainClock.advanceTimeByFrame() }

        assertThat(rule.badgeWidth()).isEqualTo(full)
        assertThat(summary.haptic()).isEqualTo(HapticFeedbackConstants.LONG_PRESS)
        assertThat(summary.started).isEqualTo(1)
    }

    @Test
    fun anAchievementThatArrivesLaterIsCelebratedThen() {
        rule.setContent(summary.content())

        rule.runOnUiThread {
            summary.state =
                finished.copy(
                    achievements = listOf(SessionAchievement("a", "Bench 100 kg", "trophy")),
                    celebrate = true,
                )
        }
        rule.waitForIdle()

        assertThat(summary.haptic()).isEqualTo(HapticFeedbackConstants.CONFIRM)
        assertThat(summary.started).isEqualTo(1)
    }

    @Test
    fun withTheSettingOffThereIsNoHaptic() {
        summary.state = finished.copy(setDoneHaptics = false)
        rule.setContent(summary.content())

        rule.runOnUiThread { summary.show() }
        rule.waitForIdle()

        assertThat(summary.haptic()).isNotEqualTo(HapticFeedbackConstants.CONFIRM)
        assertThat(summary.started).isEqualTo(1)
    }

    @Test
    fun withoutVictoriesThereIsNoCelebrationAndNoHaptic() {
        rule.setContent(summary.content())
        rule.waitForIdle()

        assertThat(summary.haptic()).isNotEqualTo(HapticFeedbackConstants.CONFIRM)
        assertThat(summary.started).isEqualTo(0)
    }
}

/** The scale that "Remove animations" gives; see `AnimationsRemovedTest`. */
private object AnimationsRemoved : MotionDurationScale {
    override val scaleFactor = 0f
}

@RunWith(RobolectricTestRunner::class)
class SummaryCelebrationWithoutAnimationsTest {
    @get:Rule
    val rule = createComposeRule(effectContext = AnimationsRemoved)

    private val summary = Summary()

    @Test
    fun theVictoriesAppearAtOnceAtTheirFullSize() {
        summary.state = finished.copy(victories = listOf(victory))
        rule.setContent(summary.content())
        val full = rule.badgeWidth()
        rule.mainClock.autoAdvance = false

        rule.runOnUiThread { summary.show() }
        rule.waitForIdle()
        repeat(FRAMES_TO_APPEAR) { rule.mainClock.advanceTimeByFrame() }

        assertThat(rule.badgeWidth()).isEqualTo(full)
    }
}
