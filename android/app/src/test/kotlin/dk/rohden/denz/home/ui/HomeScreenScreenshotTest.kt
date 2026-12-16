package dk.rohden.denz.home.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.test.junit4.v2.createComposeRule
import assertk.assertFailure
import assertk.assertions.messageContains
import dk.rohden.denz.R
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
class HomeScreenScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun homeMatchesItsGoldenAndIsAccessible() {
        rule.setContent { MatrixHost { HomeScreen() } }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("Home", case)
    }

    @Test
    fun anUnlabelledIconRegressionOnHomeFailsVerification() {
        rule.setContent {
            MatrixHost {
                Box {
                    HomeScreen()
                    IconButton(onClick = {}, Modifier.align(Alignment.Center)) {
                        Icon(painterResource(R.drawable.ic_settings), contentDescription = null)
                    }
                }
            }
        }

        assertFailure { rule.checkAccessibility() }.messageContains("SpeakableTextPresentCheck")
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.all
    }
}
