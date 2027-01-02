package dk.rohden.denz.screenshot

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.testing.string
import dk.rohden.denz.workout.ui.BriefBadgeScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

// The celebration is over, and the badge is still shown.
private const val STILL_MILLIS = 1_000L

@RunWith(ParameterizedRobolectricTestRunner::class)
class WorkoutBriefBadgeScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun theBriefBadgeMatchesItsGoldenAndLeavesSetDoneUncovered() {
        val screen = BriefBadgeScreen(rule)
        screen.celebrate()
        rule.mainClock.advanceTimeBy(STILL_MILLIS)

        val setDone = rule.onNodeWithText(string(R.string.workout_set_done))
        setDone.assertIsDisplayed()
        assertThat(screen.bounds().bottom <= setDone.getBoundsInRoot().top).isEqualTo(true)
        rule.captureMatrixScreenshot("WorkoutBriefBadge", case)
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.all.filter { it.fontScale > 1f }
    }
}
