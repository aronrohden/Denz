package dk.rohden.denz.designsystem.bodymap

import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.bodymap.BodyMapLevels
import dk.rohden.denz.domain.bodymap.Emphasis
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val WEEKLY_VOLUME = "Weekly volume: Lats high, Chest low"

/** The map with levels of another measure than a session's targets. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-xhdpi")
class BodyMapTest {
    @get:Rule
    val rule = createComposeRule()

    private var strong = Color.Unspecified
    private var light = Color.Unspecified
    private var neutral = Color.Unspecified

    @Test
    fun theSuppliedLevelsAreShownOnTheFrontAndTheBackAndReadAsOneDescription() {
        val levels = BodyMapLevels.from(mapOf("muscle.lats" to Emphasis.STRONG, "muscle.chest" to Emphasis.LIGHT))
        rule.setContent {
            DenzTheme {
                strong = MaterialTheme.colorScheme.primary
                light = MaterialTheme.colorScheme.primaryContainer
                neutral = MaterialTheme.colorScheme.surfaceContainerHighest
                BodyMap(levels, WEEKLY_VOLUME, Modifier.height(400.dp))
            }
        }

        val map = rule.onNodeWithContentDescription(WEEKLY_VOLUME)
        val node = map.fetchSemanticsNode()
        assertThat(node.children).isEmpty()
        assertThat(node.config[SemanticsProperties.ContentDescription]).containsExactly(WEEKLY_VOLUME)
        val bitmap = map.captureToImage().asAndroidBitmap()

        // A point of the artwork, in the units of the two views side by side.
        fun colorAt(
            x: Float,
            y: Float,
        ): Color {
            val scale = bitmap.height / VIEW_HEIGHT
            return Color(bitmap.getPixel((x * scale).toInt(), (y * scale).toInt()))
        }
        val back = VIEW_WIDTH + VIEW_GAP

        assertThat(colorAt(42f, 50f)).isEqualTo(light)
        assertThat(colorAt(back + 39f, 72f)).isEqualTo(strong)
        assertThat(colorAt(back + VIEW_WIDTH - 39f, 72f)).isEqualTo(strong)
        // Quads and hamstrings.
        assertThat(colorAt(38f, 125f)).isEqualTo(neutral)
        assertThat(colorAt(back + 41f, 128f)).isEqualTo(neutral)
    }
}
