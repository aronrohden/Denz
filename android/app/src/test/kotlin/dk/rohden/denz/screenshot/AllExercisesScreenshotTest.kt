package dk.rohden.denz.screenshot

import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.lifecycle.SavedStateHandle
import dk.rohden.denz.progress.ui.AllExercisesRoute
import dk.rohden.denz.testing.allExercisesViewModel
import dk.rohden.denz.testing.history
import dk.rohden.denz.testing.risingSquat
import dk.rohden.denz.testing.squat
import dk.rohden.denz.testing.trendData
import dk.rohden.denz.testing.trendViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

/** All exercises: the list on a phone, and on a tablet the list beside a selected trend. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class AllExercisesScreenshotTest(
    private val case: MatrixCase,
) {
    @get:Rule
    val rule = createComposeRule()

    @Before
    fun setUp() = case.applyToEnvironment()

    @Test
    fun theScreenMatchesItsGoldenAndIsAccessible() {
        val saved = SavedStateHandle()
        if (case.device == Device.Tablet) {
            saved["selectedExercise"] = squat.key.exerciseId
            saved["selectedOption"] = squat.key.optionId
        }
        val viewModel = allExercisesViewModel(MutableStateFlow(history()), saved)
        val trend = trendViewModel(MutableStateFlow(trendData(risingSquat(), name = squat.name)))
        rule.setContent {
            MatrixHost { AllExercisesRoute(viewModel, { trend }, onNavigateUp = {}, onOpenLog = {}) }
        }
        // The chart's model is built off the main thread and drawn before it is captured.
        repeat(DRAWS) {
            rule.waitForIdle()
            rule.onRoot().captureToImage()
            Thread.sleep(PAUSE_MILLIS)
        }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("AllExercises", case)
    }

    companion object {
        private const val DRAWS = 5
        private const val PAUSE_MILLIS = 50L

        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.all
    }
}
