package dk.rohden.denz.progress.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.ShowBarsAtContentTop
import dk.rohden.denz.designsystem.cappedContentWidth
import dk.rohden.denz.designsystem.chart.ChartAxisFormatters
import dk.rohden.denz.designsystem.chart.ChartPoint
import dk.rohden.denz.designsystem.chart.DenzChartModel
import dk.rohden.denz.designsystem.chart.DenzLineChart
import dk.rohden.denz.designsystem.chart.chartDescription
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.designsystem.theme.withTabularFigures
import dk.rohden.denz.domain.progress.TrendMetric
import dk.rohden.denz.domain.progress.TrendPoint
import dk.rohden.denz.domain.progress.TrendRange
import dk.rohden.denz.records.ui.recordNamedText
import dk.rohden.denz.records.ui.shown
import kotlin.math.abs

private val Gutter = 24.dp

/** The trend of one exercise: its metric and range choices, the summary, the chart and the values as a list. */
@Composable
internal fun TrendDetailPane(
    state: TrendUiState,
    onSelectMetric: (TrendMetric) -> Unit,
    onSelectRange: (TrendRange) -> Unit,
    onOpenLog: (String) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    ShowBarsAtContentTop(listState)
    val row = Modifier.cappedContentWidth().fillMaxWidth().padding(horizontal = Gutter)
    val newestFirst = remember(state.points) { state.points.asReversed() }
    val formatters = rememberValueFormatters(state)
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        state = listState,
        contentPadding = contentPadding,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (!state.loaded) return@LazyColumn
        val metric = state.metric
        if (metric == null || formatters == null) {
            item(key = "unavailable") {
                Text(
                    stringResource(R.string.trend_unavailable),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = row.padding(vertical = 12.dp),
                )
            }
            return@LazyColumn
        }
        item(key = "choices") { TrendChoices(state, onSelectMetric, onSelectRange, row) }
        item(key = "summary") { TrendSummaryText(state, formatters, row.padding(vertical = 8.dp)) }
        item(key = "chart") { TrendChart(state, metric, onSelectRange, row) }
        items(newestFirst, key = { it.workoutId }, contentType = { "point" }) { point ->
            TrendValueRow(point, formatters, onOpenLog, Modifier.cappedContentWidth())
        }
    }
}

@Composable
private fun rememberValueFormatters(state: TrendUiState): ChartAxisFormatters? {
    val resources = LocalResources.current
    val regional = LocalRegionalSettings.current
    val metric = state.metric ?: return null
    return remember(resources, regional, metric, state.units, state.points) {
        val largest = state.points.maxOfOrNull { it.value } ?: 0.0
        ChartAxisFormatters(resources, regional, metric.kind, state.units, largest)
    }
}

@Composable
private fun TrendChoices(
    state: TrendUiState,
    onSelectMetric: (TrendMetric) -> Unit,
    onSelectRange: (TrendRange) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            state.metrics.forEach { metric ->
                FilterChip(
                    selected = metric == state.metric,
                    onClick = { onSelectMetric(metric) },
                    label = { Text(stringResource(metric.label)) },
                )
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TrendRange.entries.forEach { range ->
                FilterChip(
                    selected = range == state.range,
                    onClick = { onSelectRange(range) },
                    label = { Text(stringResource(range.label)) },
                )
            }
        }
    }
}

@Composable
private fun TrendSummaryText(
    state: TrendUiState,
    formatters: ChartAxisFormatters,
    modifier: Modifier = Modifier,
) {
    val summary = state.summary ?: return
    val style = MaterialTheme.typography.bodyLarge.withTabularFigures()
    Column(modifier) {
        summary.latest?.let {
            Text(stringResource(R.string.trend_latest, formatters.value(it)), style = style)
        }
        summary.change?.let {
            val sign =
                when {
                    it > 0 -> "+"
                    it < 0 -> "−"
                    else -> ""
                }
            Text(stringResource(R.string.trend_change, sign + formatters.value(abs(it))), style = style)
        }
        summary.currentRecord?.let {
            Text(
                stringResource(R.string.trend_record, recordNamedText(it.shown(), state.convention, state.units)),
                style = style,
            )
        }
    }
}

@Composable
private fun TrendChart(
    state: TrendUiState,
    metric: TrendMetric,
    onSelectRange: (TrendRange) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val summary = state.summary
        if (summary != null && summary.count > 0) {
            val resources = LocalResources.current
            val locale = LocalRegionalSettings.current.locale
            val description =
                resources.chartDescription(
                    stringResource(metric.label),
                    stringResource(state.range.spokenLabel),
                    summary,
                    metric.kind,
                    state.units,
                    locale,
                )
            val model =
                remember(state.chartPoints, metric, state.units, state.focusedDate) {
                    DenzChartModel(
                        listOf(state.chartPoints.map { ChartPoint(it.date, it.value, it.isRecord) }),
                        metric.kind,
                        state.units,
                        state.focusedDate,
                    )
                }
            DenzLineChart(model, description)
        }
        if (state.hasOtherPoints) {
            Text(stringResource(R.string.trend_none_in_range), style = MaterialTheme.typography.bodyLarge)
            TextButton(onClick = { onSelectRange(TrendRange.ALL) }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.trend_show_all))
            }
        } else if (state.points.size < 2) {
            Text(stringResource(R.string.trend_not_enough), style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun TrendValueRow(
    point: TrendPoint,
    formatters: ChartAxisFormatters,
    onOpenLog: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier
            .fillMaxWidth()
            .clickable(onClickLabel = stringResource(R.string.trend_open_workout), role = Role.Button) {
                onOpenLog(point.workoutId)
            }.heightIn(min = 48.dp)
            .padding(horizontal = Gutter, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            regionalDate(point.date),
            Modifier.padding(end = 12.dp),
            style = MaterialTheme.typography.bodyLarge,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (point.isRecord) {
                Icon(
                    painterResource(DenzIcons.Trophy.drawable),
                    contentDescription = stringResource(R.string.chart_personal_record),
                    modifier = Modifier.size(18.dp),
                    tint = DenzTheme.semanticColors.personalRecord,
                )
            }
            Text(formatters.value(point.value), style = MaterialTheme.typography.bodyLarge.withTabularFigures())
        }
    }
}
