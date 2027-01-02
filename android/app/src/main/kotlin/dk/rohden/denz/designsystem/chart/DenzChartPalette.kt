package dk.rohden.denz.designsystem.chart

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dk.rohden.denz.designsystem.theme.Clay
import dk.rohden.denz.designsystem.theme.DarkPersonalRecordGold
import dk.rohden.denz.designsystem.theme.DarkTertiary
import dk.rohden.denz.designsystem.theme.Fjord
import dk.rohden.denz.designsystem.theme.Kelp
import dk.rohden.denz.designsystem.theme.LightPersonalRecordGold
import dk.rohden.denz.designsystem.theme.LightSecondary
import dk.rohden.denz.designsystem.theme.Mist
import dk.rohden.denz.designsystem.theme.Organza
import dk.rohden.denz.designsystem.theme.Zucchini

private val TriangleShape =
    GenericShape { size, _ ->
        moveTo(size.width / 2, 0f)
        lineTo(size.width, size.height)
        lineTo(0f, size.height)
        close()
    }

private val InvertedTriangleShape =
    GenericShape { size, _ ->
        moveTo(0f, 0f)
        lineTo(size.width, 0f)
        lineTo(size.width / 2, size.height)
        close()
    }

private val PlusShape =
    GenericShape { size, _ ->
        val near = size.width / 3
        val far = size.width - near
        moveTo(near, 0f)
        lineTo(far, 0f)
        lineTo(far, near)
        lineTo(size.width, near)
        lineTo(size.width, far)
        lineTo(far, far)
        lineTo(far, size.height)
        lineTo(near, size.height)
        lineTo(near, far)
        lineTo(0f, far)
        lineTo(0f, near)
        lineTo(near, near)
        close()
    }

/** The shape of a record point, which no series uses. */
internal val RecordPointShape: Shape =
    GenericShape { size, _ ->
        moveTo(size.width / 2, 0f)
        lineTo(size.width, size.height / 2)
        lineTo(size.width / 2, size.height)
        lineTo(0f, size.height / 2)
        close()
    }

@Immutable
data class ChartDash(
    val length: Dp,
    val gap: Dp,
    val rounded: Boolean = false,
)

@Immutable
data class ChartSeriesStyle(
    val color: Color,
    /** Null for a solid line. */
    val dash: ChartDash?,
    val point: Shape,
)

/** The series of branding.md in order, each also told apart by its line and its points. */
object DenzChartPalette {
    private val strokes: List<Pair<ChartDash?, Shape>> =
        listOf(
            null to CircleShape,
            ChartDash(8.dp, 4.dp) to RectangleShape,
            ChartDash(1.dp, 4.dp, rounded = true) to TriangleShape,
            ChartDash(14.dp, 4.dp) to InvertedTriangleShape,
            ChartDash(4.dp, 2.dp) to PlusShape,
        )

    val light: List<ChartSeriesStyle> =
        styles(listOf(Kelp, Fjord, Clay, LightSecondary, LightPersonalRecordGold))

    val dark: List<ChartSeriesStyle> =
        styles(listOf(Mist, Organza, Zucchini, DarkTertiary, DarkPersonalRecordGold))

    val current: List<ChartSeriesStyle>
        @Composable @ReadOnlyComposable
        get() = if (isSystemInDarkTheme()) dark else light

    private fun styles(colors: List<Color>) =
        colors.zip(strokes) { color, (dash, point) -> ChartSeriesStyle(color, dash, point) }
}
