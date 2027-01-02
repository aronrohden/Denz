package dk.rohden.denz.screenshot

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import dk.rohden.denz.designsystem.chart.ChartPoint
import dk.rohden.denz.designsystem.chart.DenzChartModel
import dk.rohden.denz.designsystem.chart.DenzLineChart
import dk.rohden.denz.designsystem.chart.DenzMiniChart
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.ValueKind
import dk.rohden.denz.domain.units.WeightUnit
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import java.time.LocalDate

/** A lift over half a year with record points, a mini chart, and two series told apart without colour. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class TrendChartScreenshotTest(
    private val case: MatrixCase,
) {
    @get:Rule
    val rule = createComposeRule()

    @Before
    fun setUp() = case.applyToEnvironment()

    @Test
    fun theChartsMatchTheirGoldenAndAreAccessible() = capture("TrendChart")

    @Test
    fun theChartsInGreyscaleMatchTheirGolden() =
        capture(
            "TrendChartGreyscale",
            Modifier.graphicsLayer {
                colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
            },
        )

    private fun points(values: List<Double>) =
        values.mapIndexed { index, value ->
            ChartPoint(LocalDate.parse("2026-03-03").plusDays(index * 36L), value, isRecord = index == 3)
        }

    private fun capture(
        subject: String,
        modifier: Modifier = Modifier,
    ) {
        val units = UnitDefaults(WeightUnit.KG, DistanceUnit.KM)
        val lift = points(listOf(100.0, 102.5, 101.0, 105.0, 103.0, 104.0))
        val single = DenzChartModel(listOf(lift), ValueKind.WEIGHT, units, focusedDate = lift[3].date)
        val two = single.copy(series = listOf(lift, points(listOf(90.0, 92.0, 94.0, 96.0, 98.0, 100.0))))
        rule.setContent {
            MatrixHost {
                Surface(modifier) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        DenzLineChart(single, "Top set")
                        DenzMiniChart(single, "Bodyweight")
                        DenzLineChart(two, "Journey")
                    }
                }
            }
        }
        // The models are built off the main thread and drawn before they are captured.
        repeat(DRAWS) {
            rule.waitForIdle()
            rule.onRoot().captureToImage()
            Thread.sleep(PAUSE_MILLIS)
        }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot(subject, case)
    }

    companion object {
        private const val DRAWS = 5
        private const val PAUSE_MILLIS = 50L

        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.of(Device.Phone)
    }
}
