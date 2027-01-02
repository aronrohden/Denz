package dk.rohden.denz.screenshot

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import dk.rohden.denz.domain.progress.Consistency
import dk.rohden.denz.progress.ui.ConsistencyStrip
import dk.rohden.denz.testing.mixedStrip
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

/** A segment of every status, and the count shown without a program. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class ConsistencyStripScreenshotTest(
    private val case: MatrixCase,
) {
    @get:Rule
    val rule = createComposeRule()

    @Before
    fun setUp() = case.applyToEnvironment()

    @Test
    fun theStripMatchesItsGoldenAndIsAccessible() = capture("ConsistencyStrip")

    @Test
    fun theStripInGreyscaleMatchesItsGolden() =
        capture(
            "ConsistencyStripGreyscale",
            Modifier.graphicsLayer {
                colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
            },
        )

    private fun capture(
        subject: String,
        modifier: Modifier = Modifier,
    ) {
        rule.setContent {
            MatrixHost {
                Surface(modifier) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        ConsistencyStrip(mixedStrip())
                        ConsistencyStrip(Consistency.WorkoutsOnly(2))
                    }
                }
            }
        }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot(subject, case)
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.of(Device.Phone)
    }
}
