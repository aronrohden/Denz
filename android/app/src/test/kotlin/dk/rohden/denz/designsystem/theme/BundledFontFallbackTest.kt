package dk.rohden.denz.designsystem.theme

import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEqualTo
import dk.rohden.denz.R
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val SAMPLE = "Squat 100.5 kg Wiggly"

@RunWith(RobolectricTestRunner::class)
class BundledFontFallbackTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun textRendersAtOnceInTheBundledFontWhenTheFontProviderIsUnavailable() {
        val bundledInter =
            FontFamily(
                Font(
                    R.font.inter,
                    FontWeight.Normal,
                    variationSettings = FontVariation.Settings(FontVariation.weight(400)),
                ),
            )
        var themed = 0
        var bundled = 0
        var platformDefault = 0
        rule.setContent {
            val measurer = rememberTextMeasurer()
            themed = measurer.measure(SAMPLE, DenzTypography.bodyLarge).size.width
            bundled = measurer.measure(SAMPLE, DenzTypography.bodyLarge.copy(fontFamily = bundledInter)).size.width
            platformDefault =
                measurer.measure(SAMPLE, DenzTypography.bodyLarge.copy(fontFamily = FontFamily.SansSerif)).size.width
            Text(SAMPLE, style = DenzTypography.bodyLarge)
        }

        rule.onNodeWithText(SAMPLE).assertIsDisplayed()
        assertThat(themed).isEqualTo(bundled)
        assertThat(themed).isNotEqualTo(platformDefault)
    }
}
