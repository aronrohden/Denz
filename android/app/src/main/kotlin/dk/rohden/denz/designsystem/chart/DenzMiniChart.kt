package dk.rohden.denz.designsystem.chart

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.Zoom
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoScrollState
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoZoomState

private val MINI_HEIGHT = 56.dp

/**
 * A small line without axes that takes no input, so that a swipe over it still switches views. It is read as
 * [contentDescription].
 */
@Composable
fun DenzMiniChart(
    model: DenzChartModel,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    val series = remember(model) { model.drawableSeries }
    if (series.isEmpty()) return
    val producer = rememberProducer(series, verticalLabelCount(1f), wholeNumbers = false, toDisplay = { it })
    Box(
        modifier.height(MINI_HEIGHT).clearAndSetSemantics {
            this.contentDescription = contentDescription
            role = Role.Image
        },
    ) {
        CartesianChartHost(
            chart =
                rememberCartesianChart(
                    rememberLines(series.size, showsPoints = false, thickness = 2.dp),
                    getXStep = { _, _, _ -> 1.0 },
                ),
            modelProducer = producer,
            modifier = Modifier.fillMaxSize(),
            scrollState = rememberVicoScrollState(scrollEnabled = false),
            zoomState = rememberVicoZoomState(zoomEnabled = false, initialZoom = Zoom.Content),
            animationSpec = null,
            initialAnimationSpec = null,
            chartAreaHeight = MINI_HEIGHT,
        )
    }
}
