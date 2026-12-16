package dk.rohden.denz.designsystem.theme

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import assertk.assertFailure
import assertk.assertions.messageContains
import dk.rohden.denz.screenshot.MatrixCase
import dk.rohden.denz.screenshot.MatrixHost
import dk.rohden.denz.screenshot.captureMatrixScreenshot
import dk.rohden.denz.screenshot.checkAccessibility
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

@RunWith(ParameterizedRobolectricTestRunner::class)
class ThemeSampleScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun themeSampleMatchesItsGoldenAndIsAccessible() {
        rule.setContent { MatrixHost { ThemeSample() } }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("ThemeSample", case)
    }

    @Test
    fun aLowContrastRegressionInTheThemeSampleFailsVerification() {
        rule.setContent {
            MatrixHost {
                Box {
                    ThemeSample()
                    Text(
                        "Decorative tone as text",
                        Modifier.align(Alignment.BottomCenter),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
            }
        }

        assertFailure { rule.checkAccessibility() }.messageContains("TextContrastCheck")
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.all
    }
}
