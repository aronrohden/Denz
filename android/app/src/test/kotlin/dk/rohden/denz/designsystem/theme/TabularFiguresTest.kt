package dk.rohden.denz.designsystem.theme

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.rememberTextMeasurer
import assertk.assertThat
import assertk.assertions.isEqualTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TabularFiguresTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun valuesShownOnTopOfEachOtherInANumericStyleLineUpInColumns() {
        var narrowDigits = 0
        var wideDigits = 0
        rule.setContent {
            val measurer = rememberTextMeasurer()
            val numeric = DenzTypography.bodyLarge.withTabularFigures()
            narrowDigits = measurer.measure("111.1", numeric).size.width
            wideDigits = measurer.measure("888.8", numeric).size.width
        }
        rule.waitForIdle()

        assertThat(narrowDigits).isEqualTo(wideDigits)
    }

    @Test
    fun theNumericStyleEnablesTabularFiguresAndKeepsTheBaseStyle() {
        val numeric = DenzTypography.titleMedium.withTabularFigures()

        assertThat(numeric.fontFeatureSettings).isEqualTo("tnum")
        assertThat(numeric.fontFamily).isEqualTo(DenzTypography.titleMedium.fontFamily)
        assertThat(numeric.fontSize).isEqualTo(DenzTypography.titleMedium.fontSize)
    }
}
