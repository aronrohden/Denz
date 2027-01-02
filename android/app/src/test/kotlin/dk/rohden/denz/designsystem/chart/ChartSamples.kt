package dk.rohden.denz.designsystem.chart

import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.ValueKind
import dk.rohden.denz.domain.units.WeightUnit
import java.time.LocalDate

internal val FIRST_DAY: LocalDate = LocalDate.parse("2026-03-03")

private val values = listOf(100.0, 102.5, 101.0, 105.0, 103.0, 110.0)

/** A lift over half a year with two records. */
internal fun sampleModel(
    units: UnitDefaults = UnitDefaults(WeightUnit.KG, DistanceUnit.KM),
    focusedDate: LocalDate? = null,
    kind: ValueKind = ValueKind.WEIGHT,
) = DenzChartModel(
    series =
        listOf(
            values.mapIndexed { index, value ->
                ChartPoint(FIRST_DAY.plusDays(index * 36L), value, isRecord = index == 3 || index == 5)
            },
        ),
    kind = kind,
    units = units,
    focusedDate = focusedDate,
)
