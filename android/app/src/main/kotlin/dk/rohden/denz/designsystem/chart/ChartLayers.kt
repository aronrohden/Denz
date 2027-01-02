package dk.rohden.denz.designsystem.chart

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianLayerRangeProvider
import com.patrykandpatrick.vico.compose.cartesian.data.LineCartesianLayerModel
import com.patrykandpatrick.vico.compose.cartesian.data.lineModel
import com.patrykandpatrick.vico.compose.cartesian.layer.LineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLine
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.compose.common.Fill
import com.patrykandpatrick.vico.compose.common.component.rememberShapeComponent
import com.patrykandpatrick.vico.compose.common.data.ExtraStore
import dk.rohden.denz.designsystem.theme.DenzTheme

private val POINT_SIZE = 7.dp
private val RECORD_POINT_SIZE = 13.dp
private val RECORD_OUTLINE = 1.5.dp

private data class RecordPlace(
    val day: Double,
    val value: Double,
)

private val RecordPlaces = ExtraStore.Key<Set<RecordPlace>>()
private val Intervals = ExtraStore.Key<Int>()
private val WholeNumbers = ExtraStore.Key<Boolean>()

// One instance for every chart: what it needs to know comes with the model, in step with its values.
private val Fitted =
    object : CartesianLayerRangeProvider {
        override fun getMinY(
            minY: Double,
            maxY: Double,
            extraStore: ExtraStore,
        ) = range(minY, maxY, extraStore).start

        override fun getMaxY(
            minY: Double,
            maxY: Double,
            extraStore: ExtraStore,
        ) = range(minY, maxY, extraStore).endInclusive

        private fun range(
            minY: Double,
            maxY: Double,
            extraStore: ExtraStore,
        ) = fittedRange(minY, maxY, extraStore[Intervals], extraStore[WholeNumbers])
    }

/**
 * The producer of a chart, fed with [series] in the units they are read in. It builds its model off the main thread.
 */
@Composable
internal fun rememberProducer(
    series: List<List<ChartPoint>>,
    labels: Int,
    wholeNumbers: Boolean,
    toDisplay: (Double) -> Double,
): CartesianChartModelProducer {
    val producer = remember { CartesianChartModelProducer() }
    val values = remember(series, toDisplay) { series.map { points -> points.map { toDisplay(it.value) } } }
    LaunchedEffect(series, values, labels, wholeNumbers) {
        producer.runTransaction {
            lineModel {
                series.forEachIndexed { index, points ->
                    series(points.map { it.date.toEpochDay() }, values[index])
                }
            }
            extras { store ->
                store[RecordPlaces] =
                    series
                        .flatMapIndexed { index, points ->
                            points.mapIndexedNotNull { at, point ->
                                RecordPlace(point.date.toEpochDay().toDouble(), values[index][at])
                                    .takeIf { point.isRecord }
                            }
                        }.toSet()
                store[Intervals] = labels - 1
                store[WholeNumbers] = wholeNumbers
            }
        }
    }
    return producer
}

private class RecordAwarePoints(
    private val point: LineCartesianLayer.Point?,
    private val record: LineCartesianLayer.Point,
) : LineCartesianLayer.PointProvider {
    override fun getPoint(
        entry: LineCartesianLayerModel.Entry,
        extraStore: ExtraStore,
    ) = if (RecordPlace(entry.x, entry.y) in extraStore.getOrNull(RecordPlaces).orEmpty()) record else point

    override fun getLargestPoint(extraStore: ExtraStore) = record
}

/** Lines styled by their place in the palette. Record points are gold diamonds, outlined against any line. */
@Composable
internal fun rememberLines(
    count: Int,
    showsPoints: Boolean,
    thickness: Dp,
): LineCartesianLayer {
    val styles = DenzChartPalette.current
    val record =
        rememberShapeComponent(
            fill = Fill(DenzTheme.semanticColors.personalRecord),
            shape = RecordPointShape,
            strokeFill = Fill(MaterialTheme.colorScheme.onSurface),
            strokeThickness = RECORD_OUTLINE,
        )
    val lines =
        List(count) { index ->
            val style = styles[index % styles.size]
            val shape = rememberShapeComponent(Fill(style.color), style.point)
            val points =
                remember(shape, record, showsPoints) {
                    RecordAwarePoints(
                        LineCartesianLayer.Point(shape, POINT_SIZE).takeIf { showsPoints },
                        LineCartesianLayer.Point(record, RECORD_POINT_SIZE),
                    )
                }
            val stroke =
                remember(style, thickness) {
                    style.dash?.let {
                        LineCartesianLayer.LineStroke.Dashed(
                            thickness = thickness,
                            cap = if (it.rounded) StrokeCap.Round else StrokeCap.Butt,
                            dashLength = it.length,
                            gapLength = it.gap,
                        )
                    } ?: LineCartesianLayer.LineStroke.Continuous(thickness)
                }
            LineCartesianLayer.rememberLine(
                fill = remember(style) { LineCartesianLayer.LineFill.single(Fill(style.color)) },
                stroke = stroke,
                pointProvider = points,
            )
        }
    return rememberLineCartesianLayer(
        lineProvider = remember(lines) { LineCartesianLayer.LineProvider.series(lines) },
        rangeProvider = Fitted,
    )
}
