package dk.rohden.denz.designsystem.chart

import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.Zoom
import com.patrykandpatrick.vico.compose.cartesian.axis.Axis
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.rememberAxisGuidelineComponent
import com.patrykandpatrick.vico.compose.cartesian.axis.rememberAxisLabelComponent
import com.patrykandpatrick.vico.compose.cartesian.axis.rememberAxisLineComponent
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.marker.CartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.marker.CartesianMarkerVisibilityListener
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoScrollState
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoZoomState
import com.patrykandpatrick.vico.compose.common.Fill
import com.patrykandpatrick.vico.compose.common.ProvideVicoTheme
import com.patrykandpatrick.vico.compose.common.component.rememberLineComponent
import com.patrykandpatrick.vico.compose.common.component.rememberShapeComponent
import com.patrykandpatrick.vico.compose.m3.common.rememberM3VicoTheme
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.theme.DenzMotion
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.designsystem.theme.withTabularFigures
import dk.rohden.denz.domain.units.ValueKind
import java.time.LocalDate

private val CHART_HEIGHT = 220.dp
private val CHART_HEIGHT_LARGE_FONT = 280.dp
private val DATE_LABEL_GAP = 16.dp
private val RING_RADIUS = 9.dp
private const val MONTHS = 12
private const val WIDE_DAY = 28

/**
 * A line chart that fits its range without zoom or scroll. A tap or a sideways drag inspects the nearest date, whose
 * values are shown above; vertical drags are left to the screen. The chart is read as [contentDescription].
 */
@Composable
fun DenzLineChart(
    model: DenzChartModel,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    val series = remember(model) { model.drawableSeries }
    if (series.isEmpty()) return
    val resources = LocalResources.current
    val regional = LocalRegionalSettings.current
    val formatters =
        remember(resources, regional, model.kind, model.units, series) {
            val largest = series.maxOf { points -> points.maxOf { it.value } }
            ChartAxisFormatters(resources, regional, model.kind, model.units, largest)
        }
    var inspected by remember { mutableStateOf<LocalDate?>(null) }
    val fontScale = LocalDensity.current.fontScale
    val height = if (verticalLabelCount(fontScale) < verticalLabelCount(1f)) CHART_HEIGHT_LARGE_FONT else CHART_HEIGHT

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (model.kind == ValueKind.PACE) {
            Text(stringResource(R.string.chart_lower_is_faster), style = MaterialTheme.typography.bodySmall)
        }
        ChartReadout(model, (inspected ?: model.focusedDate)?.toEpochDay(), formatters)
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(height)
                .pointerInput(Unit) { detectHorizontalDragGestures { change, _ -> change.consume() } }
                .clearAndSetSemantics {
                    this.contentDescription = contentDescription
                    role = Role.Image
                },
        ) {
            InteractiveChart(
                series = series,
                model = model,
                formatters = formatters,
                width = maxWidth,
                height = height,
                onInspect = { inspected = it },
            )
        }
    }
}

// The values of the inspected date. It keeps its height while nothing is inspected, so the chart never moves.
@Composable
private fun ChartReadout(
    model: DenzChartModel,
    day: Long?,
    formatters: ChartAxisFormatters,
) {
    val all = model.drawableSeries.flatten()
    val shown = all.filter { it.date.toEpochDay() == day }
    val placeholder = shown.isEmpty()
    val points = shown.ifEmpty { listOfNotNull(all.lastOrNull { it.isRecord } ?: all.lastOrNull()) }
    FlowRow(
        Modifier
            .fillMaxWidth()
            .then(if (placeholder) Modifier.alpha(0f).clearAndSetSemantics {} else Modifier),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        val style = MaterialTheme.typography.titleMedium.withTabularFigures()
        points.forEach { point ->
            Text(
                stringResource(R.string.record_dated, formatters.value(point.value), formatters.date(point.date)),
                style = style,
            )
        }
        if (points.any { it.isRecord }) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(
                    painterResource(DenzIcons.Trophy.drawable),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = DenzTheme.semanticColors.personalRecord,
                )
                Text(stringResource(R.string.chart_personal_record), style = style)
            }
        }
    }
}

@Composable
private fun InteractiveChart(
    series: List<List<ChartPoint>>,
    model: DenzChartModel,
    formatters: ChartAxisFormatters,
    width: Dp,
    height: Dp,
    onInspect: (LocalDate?) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val labelStyle =
        MaterialTheme.typography.labelSmall
            .withTabularFigures()
            .copy(color = colors.onSurfaceVariant)
    val labels = verticalLabelCount(LocalDensity.current.fontScale)
    val producer =
        rememberProducer(series, labels, model.kind == ValueKind.REPS, remember(formatters) { formatters::toDisplay })
    val marker = rememberInspectionMarker()
    val listener = rememberInspectionListener(onInspect)

    ProvideVicoTheme(
        rememberM3VicoTheme(
            lineCartesianLayerColors = DenzChartPalette.current.map { it.color },
            lineColor = colors.outlineVariant,
            textColor = colors.onSurfaceVariant,
        ),
    ) {
        CartesianChartHost(
            chart =
                rememberCartesianChart(
                    rememberLines(series.size, showsPoints = true, thickness = 2.dp),
                    startAxis = rememberValueAxis(formatters, labelStyle, labels),
                    bottomAxis = rememberDateAxis(series, formatters, labelStyle, width),
                    marker = marker,
                    markerVisibilityListener = listener,
                    persistentMarkers =
                        remember(marker, model.focusedDate) {
                            model.focusedDate?.let { date -> { _ -> marker at date.toEpochDay() } }
                        },
                    // Dates are days, however far apart the points happen to be.
                    getXStep = { _, _, _ -> 1.0 },
                    markerController = remember { InspectionController() },
                ),
            modelProducer = producer,
            modifier = Modifier.fillMaxSize(),
            scrollState = rememberVicoScrollState(scrollEnabled = false),
            zoomState = rememberVicoZoomState(zoomEnabled = false, initialZoom = Zoom.Content),
            animationSpec = remember { tween(DenzMotion.COMPONENT_MILLIS, easing = DenzMotion.EmphasizedDecelerate) },
            initialAnimationSpec = null,
            chartAreaHeight = height,
        )
    }
}

@Composable
private fun rememberValueAxis(
    formatters: ChartAxisFormatters,
    style: TextStyle,
    labels: Int,
): VerticalAxis<Axis.Position.Vertical.Start> {
    val gridColor = Fill(MaterialTheme.colorScheme.outlineVariant)
    return VerticalAxis.rememberStart(
        line = rememberAxisLineComponent(fill = gridColor),
        label = rememberAxisLabelComponent(style = style),
        valueFormatter =
            remember(formatters) { CartesianValueFormatter { _, value, _ -> formatters.axisLabel(value) } },
        tick = null,
        guideline = rememberAxisGuidelineComponent(fill = gridColor),
        itemPlacer = remember(labels) { VerticalAxis.ItemPlacer.count({ labels }) },
    )
}

@Composable
private fun rememberDateAxis(
    series: List<List<ChartPoint>>,
    formatters: ChartAxisFormatters,
    style: TextStyle,
    width: Dp,
): HorizontalAxis<Axis.Position.Horizontal.Bottom> {
    val span =
        remember(series) {
            val days = series.flatten().map { it.date.toEpochDay() }
            days.max() - days.min()
        }
    val spacing = rememberDateSpacing(series, span, formatters, style, width)
    return HorizontalAxis.rememberBottom(
        line = rememberAxisLineComponent(fill = Fill(MaterialTheme.colorScheme.outlineVariant)),
        label = rememberAxisLabelComponent(style = style),
        valueFormatter =
            remember(formatters, span) {
                CartesianValueFormatter { _, value, _ ->
                    formatters.axisDate(LocalDate.ofEpochDay(value.toLong()), span)
                }
            },
        guideline = null,
        itemPlacer = remember(spacing) { HorizontalAxis.ItemPlacer.aligned({ spacing }) },
    )
}

// Labels that fit beside each other at the current text size, leaving room for the value axis and the outermost labels.
@Composable
private fun rememberDateSpacing(
    series: List<List<ChartPoint>>,
    span: Long,
    formatters: ChartAxisFormatters,
    style: TextStyle,
    width: Dp,
): Int {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    return remember(series, span, formatters, style, density, width) {
        fun widthOf(text: String) =
            measurer
                .measure(text, style)
                .size.width
                .toFloat()
        val points = series.flatten()
        val first = points.minOf { it.date }
        val dateWidth =
            (1..MONTHS).maxOf { widthOf(formatters.axisDate(LocalDate.of(first.year, it, WIDE_DAY), span)) }
        val valueWidth =
            maxOf(
                widthOf(formatters.value(points.minOf { it.value })),
                widthOf(formatters.value(points.maxOf { it.value })),
            )
        with(density) {
            dateLabelSpacing(span, width.toPx() - valueWidth - dateWidth, dateWidth, DATE_LABEL_GAP.toPx())
        }
    }
}

@Composable
private fun rememberInspectionListener(onInspect: (LocalDate?) -> Unit): CartesianMarkerVisibilityListener =
    remember(onInspect) {
        object : CartesianMarkerVisibilityListener {
            override fun onShown(
                marker: CartesianMarker,
                targets: List<CartesianMarker.Target>,
            ) = inspect(targets)

            override fun onUpdated(
                marker: CartesianMarker,
                targets: List<CartesianMarker.Target>,
            ) = inspect(targets)

            override fun onHidden(marker: CartesianMarker) = onInspect(null)

            private fun inspect(targets: List<CartesianMarker.Target>) {
                onInspect(targets.firstOrNull()?.let { LocalDate.ofEpochDay(it.x.toLong()) })
            }
        }
    }

@Composable
private fun rememberInspectionMarker(): InspectionMarker {
    val colors = MaterialTheme.colorScheme
    val guideline = rememberLineComponent(Fill(colors.outline), thickness = 1.dp)
    val ring =
        rememberShapeComponent(
            fill = Fill.Transparent,
            shape = CircleShape,
            strokeFill = Fill(colors.onSurface),
            strokeThickness = 2.dp,
        )
    return remember(guideline, ring) { InspectionMarker(guideline, ring, RING_RADIUS) }
}
