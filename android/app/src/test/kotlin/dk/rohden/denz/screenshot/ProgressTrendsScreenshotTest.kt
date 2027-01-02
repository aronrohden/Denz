package dk.rohden.denz.screenshot

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.v2.createComposeRule
import dk.rohden.denz.progress.ui.ProgressView
import dk.rohden.denz.testing.dumbbellRow
import dk.rohden.denz.testing.squatRow
import dk.rohden.denz.testing.trendsState
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

/** The TRENDS section of the Progress view. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class ProgressTrendsScreenshotTest(
    private val case: MatrixCase,
) {
    @get:Rule
    val rule = createComposeRule()

    @Before
    fun setUp() = case.applyToEnvironment()

    @Test
    fun theSectionMatchesItsGoldenAndIsAccessible() {
        rule.setContent {
            MatrixHost {
                Surface {
                    ProgressView(trendsState(squatRow(), dumbbellRow()), PaddingValues(), onOpenMuscleGroup = {})
                }
            }
        }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("ProgressTrends", case)
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.all
    }
}
