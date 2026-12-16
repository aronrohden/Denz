package dk.rohden.denz.designsystem.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.isEqualTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DenzShapesTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun themeCarriesTheBrandCornerScale() {
        lateinit var shapes: Shapes
        rule.setContent { DenzTheme { shapes = MaterialTheme.shapes } }
        rule.waitForIdle()

        assertThat(shapes.extraSmall).isEqualTo(RoundedCornerShape(6.dp))
        assertThat(shapes.small).isEqualTo(RoundedCornerShape(10.dp))
        assertThat(shapes.medium).isEqualTo(RoundedCornerShape(16.dp))
        assertThat(shapes.large).isEqualTo(RoundedCornerShape(24.dp))
        assertThat(shapes.extraLarge).isEqualTo(RoundedCornerShape(32.dp))
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun cardUsesMediumCornersSheetTopUsesExtraLargeCornersAndButtonHasFullyRoundedEnds() {
        var card = RectangleShape
        var sheet = RectangleShape
        var button = RectangleShape
        var density = Density(1f)
        rule.setContent {
            DenzTheme {
                card = CardDefaults.shape
                sheet = BottomSheetDefaults.ExpandedShape
                button = ButtonDefaults.shape
                density = LocalDensity.current
            }
        }
        rule.waitForIdle()

        val size = Size(400f, 120f)
        val cardOutline = card.outlineOf(size, density)
        val sheetOutline = sheet.outlineOf(size, density)
        val buttonOutline = button.outlineOf(size, density)

        assertThat(cardOutline.roundRect.topLeftCornerRadius.x).isEqualTo(with(density) { 16.dp.toPx() })
        assertThat(cardOutline.roundRect.bottomRightCornerRadius.x).isEqualTo(with(density) { 16.dp.toPx() })
        assertThat(sheetOutline.roundRect.topLeftCornerRadius.x).isEqualTo(with(density) { 32.dp.toPx() })
        assertThat(sheetOutline.roundRect.topRightCornerRadius.x).isEqualTo(with(density) { 32.dp.toPx() })
        assertThat(sheetOutline.roundRect.bottomLeftCornerRadius.x).isEqualTo(0f)
        assertThat(buttonOutline.roundRect.topLeftCornerRadius.x).isEqualTo(size.height / 2)
        assertThat(buttonOutline.roundRect.bottomRightCornerRadius.x).isEqualTo(size.height / 2)
    }

    @Test
    fun chipsUseThePillShapeWithFullyRoundedEnds() {
        val size = Size(300f, 80f)

        val outline = PillShape.outlineOf(size, Density(1f))

        assertThat(outline.roundRect.topLeftCornerRadius.x).isEqualTo(size.height / 2)
        assertThat(outline.roundRect.bottomRightCornerRadius.x).isEqualTo(size.height / 2)
    }

    private fun Shape.outlineOf(
        size: Size,
        density: Density,
    ): Outline.Rounded = createOutline(size, LayoutDirection.Ltr, density) as Outline.Rounded
}
