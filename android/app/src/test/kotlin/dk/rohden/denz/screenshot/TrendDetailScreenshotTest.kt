package dk.rohden.denz.screenshot

import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import dk.rohden.denz.progress.ui.TrendRoute
import dk.rohden.denz.testing.risingSquat
import dk.rohden.denz.testing.trendData
import dk.rohden.denz.testing.trendViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

/** A lift's trend screen with records. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class TrendDetailScreenshotTest(
    private val case: MatrixCase,
) {
    @get:Rule
    val rule = createComposeRule()

    @Before
    fun setUp() = case.applyToEnvironment()

    @Test
    fun theTrendMatchesItsGoldenAndIsAccessible() {
        val viewModel = trendViewModel(MutableStateFlow(trendData(risingSquat())))
        rule.setContent {
            MatrixHost { TrendRoute(viewModel, onNavigateUp = {}, onOpenLog = {}) }
        }
        // The chart's model is built off the main thread and drawn before it is captured.
        repeat(DRAWS) {
            rule.waitForIdle()
            rule.onRoot().captureToImage()
            Thread.sleep(PAUSE_MILLIS)
        }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("TrendDetail", case)
    }

    companion object {
        private const val DRAWS = 5
        private const val PAUSE_MILLIS = 50L

        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.of(Device.Phone)
    }
}
