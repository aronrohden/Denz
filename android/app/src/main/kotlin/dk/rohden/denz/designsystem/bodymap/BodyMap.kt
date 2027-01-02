package dk.rohden.denz.designsystem.bodymap

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.domain.bodymap.BodyMapLevels
import dk.rohden.denz.domain.bodymap.BodyView
import dk.rohden.denz.domain.bodymap.Emphasis

private const val MAP_WIDTH = VIEW_WIDTH * 2 + VIEW_GAP
private val HATCH_SPACING = 6.dp

// Diagonal lines that cover an area of [size], each as its two ends.
private fun hatchLines(
    size: Size,
    spacing: Float,
): List<Pair<Offset, Offset>> =
    generateSequence(-size.height) { it + spacing }
        .takeWhile { it < size.width }
        .map { Offset(it, size.height) to Offset(it + size.height, 0f) }
        .toList()

/**
 * The front and the back of a body with each region at its level. It keeps the proportions of the body, so give it
 * a height. The whole map is read as [contentDescription].
 */
@Composable
fun BodyMap(
    levels: BodyMapLevels,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val body = colors.surfaceContainerHighest
    // The body is a shape to be seen, not a divider, so its edge keeps the non-text contrast.
    val edge = colors.outline
    val divide = colors.outlineVariant
    val light = colors.primaryContainer
    val strong = colors.primary
    Spacer(
        modifier
            .aspectRatio(MAP_WIDTH / VIEW_HEIGHT, matchHeightConstraintsFirst = true)
            .semantics {
                this.contentDescription = contentDescription
                role = Role.Image
            }.drawWithCache {
                val shapes = bodyShapes()
                val scale = minOf(size.width / MAP_WIDTH, size.height / VIEW_HEIGHT)
                val origin =
                    Offset((size.width - MAP_WIDTH * scale) / 2, (size.height - VIEW_HEIGHT * scale) / 2)

                fun Path.placed(view: BodyView): Path {
                    val x = origin.x + view.ordinal * (VIEW_WIDTH + VIEW_GAP) * scale
                    return Path().also {
                        it.addPath(this)
                        it.transform(
                            Matrix().apply {
                                translate(x, origin.y)
                                scale(scale, scale)
                            },
                        )
                    }
                }

                val silhouettes = BodyView.entries.map { shapes.silhouette.placed(it) }
                val regions = shapes.regions.map { (region, path) -> path.placed(region.view) to levels[region] }
                val thin = Stroke(0.5.dp.toPx())
                val outline = Stroke(1.dp.toPx())
                val bodyEdge = Stroke(1.5.dp.toPx())
                val hatch = hatchLines(size, HATCH_SPACING.toPx())
                val hatchWidth = 1.dp.toPx()
                onDrawBehind {
                    silhouettes.forEach {
                        drawPath(it, body)
                        drawPath(it, edge, style = bodyEdge)
                    }
                    regions.forEach { (path, emphasis) ->
                        when (emphasis) {
                            Emphasis.NONE -> {
                                drawPath(path, divide, style = thin)
                            }

                            // The outline sets it apart from a strong region also without colour.
                            Emphasis.LIGHT -> {
                                drawPath(path, light)
                                drawPath(path, strong, style = outline)
                            }

                            // The hatch sets it apart from a light and a strong region also without colour.
                            Emphasis.MEDIUM -> {
                                drawPath(path, light)
                                clipPath(path) {
                                    hatch.forEach { (from, to) -> drawLine(strong, from, to, hatchWidth) }
                                }
                                drawPath(path, strong, style = outline)
                            }

                            Emphasis.STRONG -> {
                                drawPath(path, strong)
                            }
                        }
                    }
                }
            },
    )
}
