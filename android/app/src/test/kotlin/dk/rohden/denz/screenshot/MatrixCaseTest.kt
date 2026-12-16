package dk.rohden.denz.screenshot

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import assertk.assertThat
import assertk.assertions.isEqualTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

@RunWith(ParameterizedRobolectricTestRunner::class)
class MatrixCaseTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun theCaseIsAppliedToTheComposition() {
        var dark: Boolean? = null
        var fontScale: Float? = null
        rule.setContent {
            dark = isSystemInDarkTheme()
            fontScale = LocalDensity.current.fontScale
            Box(Modifier.fillMaxSize())
        }

        assertThat(rule.onRoot().getUnclippedBoundsInRoot().width).isEqualTo(case.device.widthDp.dp)
        assertThat(dark).isEqualTo(case.dark)
        assertThat(fontScale).isEqualTo(case.fontScale)
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.all
    }
}
