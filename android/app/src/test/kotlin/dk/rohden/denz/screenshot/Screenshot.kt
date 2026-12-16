package dk.rohden.denz.screenshot

import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage

private const val GOLDEN_DIRECTORY = "src/test/screenshots"

fun ComposeTestRule.captureMatrixScreenshot(
    subject: String,
    case: MatrixCase,
) {
    onRoot().captureRoboImage("$GOLDEN_DIRECTORY/${subject}_${case.name}.png")
}
