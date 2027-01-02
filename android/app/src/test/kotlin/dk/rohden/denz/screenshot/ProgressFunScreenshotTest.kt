package dk.rohden.denz.screenshot

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.v2.createComposeRule
import dk.rohden.denz.progress.ui.ProgressView
import dk.rohden.denz.testing.funModel
import dk.rohden.denz.testing.funState
import dk.rohden.denz.testing.hundredTonnes
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

/** The FUN section of the Progress view with a milestone to celebrate. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class ProgressFunScreenshotTest(
    private val case: MatrixCase,
) {
    @get:Rule
    val rule = createComposeRule()

    @Before
    fun setUp() = case.applyToEnvironment()

    @Test
    fun theSectionMatchesItsGoldenAndIsAccessible() {
        val model =
            funModel(
                distances = listOf(0.0, 5_200.0, 120_000.0),
                uncounted = 45,
                celebrations = listOf(hundredTonnes()),
            )
        rule.setContent {
            MatrixHost {
                Surface {
                    ProgressView(funState(model), PaddingValues(), onOpenMuscleGroup = {})
                }
            }
        }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("ProgressFun", case)
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.all
    }
}
