package dk.rohden.denz.designsystem.chart

import androidx.compose.ui.unit.Dp
import com.patrykandpatrick.vico.compose.cartesian.CartesianDrawingContext
import com.patrykandpatrick.vico.compose.cartesian.marker.CartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.marker.CartesianMarkerController
import com.patrykandpatrick.vico.compose.cartesian.marker.Interaction
import com.patrykandpatrick.vico.compose.cartesian.marker.LineCartesianLayerMarkerTarget
import com.patrykandpatrick.vico.compose.common.component.LineComponent
import com.patrykandpatrick.vico.compose.common.component.ShapeComponent

/** A line through the inspected date and a ring around each of its points. Their values are shown above the chart. */
internal class InspectionMarker(
    private val guideline: LineComponent,
    private val ring: ShapeComponent,
    private val ringRadius: Dp,
) : CartesianMarker {
    override fun drawOverLayers(
        context: CartesianDrawingContext,
        targets: List<CartesianMarker.Target>,
    ) {
        with(context) {
            val radius = ringRadius.pixels
            targets.forEach { target ->
                guideline.drawVertical(this, target.canvasX, layerBounds.top, layerBounds.bottom)
                (target as? LineCartesianLayerMarkerTarget)?.points?.forEach { point ->
                    ring.draw(
                        this,
                        target.canvasX - radius,
                        point.canvasY - radius,
                        target.canvasX + radius,
                        point.canvasY + radius,
                    )
                }
            }
        }
    }
}

/**
 * The marker follows a pressed finger and goes when it is lifted, as a scroll that started on the chart should leave
 * nothing behind. After a tap it stays.
 */
internal class InspectionController : CartesianMarkerController {
    private var isPressed = false
    private var isTapped = false

    override val acceptsLongPress = false

    override fun shouldAcceptInteraction(
        interaction: Interaction,
        targets: List<CartesianMarker.Target>,
    ): Boolean =
        when (interaction) {
            is Interaction.Press -> {
                isPressed = true
                isTapped = false
                true
            }

            is Interaction.Tap -> {
                isTapped = true
                true
            }

            is Interaction.Move -> {
                isPressed
            }

            is Interaction.Release -> {
                isPressed = false
                !isTapped
            }

            else -> {
                false
            }
        }

    override fun shouldShowMarker(
        interaction: Interaction,
        targets: List<CartesianMarker.Target>,
    ): Boolean = interaction !is Interaction.Release
}
