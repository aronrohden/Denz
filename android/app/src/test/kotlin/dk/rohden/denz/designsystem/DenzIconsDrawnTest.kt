package dk.rohden.denz.designsystem

import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.isGreaterThan
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.testing.inkStrength
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w2400dp-h600dp")
class DenzIconsDrawnTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun everyIconIsDrawnFromItsOwnResourceWithoutNetwork() {
        rule.setContent {
            DenzTheme {
                // Wraps, so every icon keeps its size however many there are.
                FlowRow {
                    DenzIcons.entries.forEach { icon ->
                        Icon(painterResource(icon.drawable), contentDescription = icon.name, Modifier.size(48.dp))
                    }
                }
            }
        }

        DenzIcons.entries.forEach { icon ->
            val pixels = rule.onNodeWithContentDescription(icon.name).captureToImage().toPixelMap()
            val everything = IntRect(0, 0, pixels.width, pixels.height)
            assertThat(pixels.inkStrength(everything), name = icon.name).isGreaterThan(0)
        }
    }
}
