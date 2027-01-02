package dk.rohden.denz.designsystem.chart

import androidx.compose.runtime.Immutable
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.ValueKind
import java.time.LocalDate

@Immutable
data class ChartPoint(
    val date: LocalDate,
    /** In the canonical unit of the model's [ValueKind]. */
    val value: Double,
    val isRecord: Boolean = false,
)

/** What a chart draws. Series are styled by their place in [series], and empty ones are left out. */
@Immutable
data class DenzChartModel(
    val series: List<List<ChartPoint>>,
    val kind: ValueKind,
    val units: UnitDefaults,
    /** The date marked when the chart opens, such as that of a tapped record. */
    val focusedDate: LocalDate? = null,
)

internal val DenzChartModel.drawableSeries: List<List<ChartPoint>>
    get() = series.map { points -> points.filter { it.value.isFinite() } }.filter { it.isNotEmpty() }
