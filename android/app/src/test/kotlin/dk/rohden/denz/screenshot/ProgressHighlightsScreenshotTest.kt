package dk.rohden.denz.screenshot

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.v2.createComposeRule
import dk.rohden.denz.progress.ui.ProgressView
import dk.rohden.denz.testing.achievementHighlight
import dk.rohden.denz.testing.highlightRecord
import dk.rohden.denz.testing.highlightsState
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

/** The HIGHLIGHTS section of the Progress view. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class ProgressHighlightsScreenshotTest(
    private val case: MatrixCase,
) {
    @get:Rule
    val rule = createComposeRule()

    @Before
    fun setUp() = case.applyToEnvironment()

    @Test
    fun theSectionMatchesItsGoldenAndIsAccessible() {
        val entries =
            arrayOf(highlightRecord("Barbell Chest Press"), achievementHighlight()) +
                Array(5) { highlightRecord("Barbell Squat", 100.0 + it) }
        rule.setContent {
            MatrixHost {
                Surface {
                    ProgressView(highlightsState(*entries), PaddingValues(), onOpenMuscleGroup = {})
                }
            }
        }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("ProgressHighlights", case)
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.all
    }
}
