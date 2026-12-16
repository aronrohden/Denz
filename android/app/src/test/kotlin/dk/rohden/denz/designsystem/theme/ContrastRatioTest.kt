package dk.rohden.denz.designsystem.theme

import androidx.compose.ui.graphics.Color
import assertk.assertThat
import assertk.assertions.isCloseTo
import org.junit.Test

class ContrastRatioTest {
    @Test
    fun blackOnWhiteIsTheMaximumRatio() {
        assertThat(contrastRatio(Color.Black, Color.White)).isCloseTo(21.0, 0.001)
    }

    @Test
    fun fjordOnMistMatchesTheRatioPublishedInBranding() {
        assertThat(contrastRatio(Fjord, Mist)).isCloseTo(5.61, 0.01)
    }
}
