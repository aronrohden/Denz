package dk.rohden.denz.designsystem.chart

import android.content.res.Resources
import androidx.annotation.PluralsRes
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.spokenDuration
import dk.rohden.denz.domain.format.formatNumber
import dk.rohden.denz.domain.progress.TrendSummary
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.ValueKind
import dk.rohden.denz.domain.units.WeightUnit
import java.math.BigDecimal
import java.util.Locale
import kotlin.math.roundToInt

private const val METRES_PER_KILOMETRE = 1000.0

/**
 * A trend as a screen reader says it, such as "Estimated 1RM, last 6 months, 14 workouts: from 80 to 92.5 kilograms,
 * highest 92.5, lowest 80, 2 personal records". [summary] must hold at least one point.
 */
fun Resources.chartDescription(
    metric: String,
    range: String,
    summary: TrendSummary,
    kind: ValueKind,
    units: UnitDefaults,
    locale: Locale,
): String {
    val spoken = SpokenValues(this, kind, units, locale, checkNotNull(summary.highest))
    val sentence =
        getString(
            R.string.chart_summary,
            metric,
            range,
            getQuantityString(R.plurals.chart_summary_workouts, summary.count, summary.count),
            spoken.bare(checkNotNull(summary.first)),
            spoken.withUnit(checkNotNull(summary.latest)),
            spoken.bare(checkNotNull(summary.highest)),
            spoken.bare(checkNotNull(summary.lowest)),
        )
    if (summary.records == 0) return sentence
    val records = getQuantityString(R.plurals.chart_summary_records, summary.records, summary.records)
    return getString(R.string.chart_summary_with_records, sentence, records)
}

private class SpokenValues(
    private val resources: Resources,
    private val kind: ValueKind,
    private val units: UnitDefaults,
    private val locale: Locale,
    largest: Double,
) {
    private val inMetres = units.distanceUnit == DistanceUnit.KM && largest < METRES_PER_KILOMETRE

    /** A value said after or before one with the unit, so it leaves the unit out where that reads well. */
    fun bare(canonical: Double): String =
        when (kind) {
            ValueKind.WEIGHT, ValueKind.ESTIMATED_WEIGHT -> number(units.weightUnit.fromCanonical(canonical), digits)
            ValueKind.REPS -> canonical.roundToInt().toString()
            ValueKind.DURATION -> resources.spokenDuration(canonical.roundToInt())
            ValueKind.DISTANCE -> number(distance(canonical), digits)
            ValueKind.PACE -> resources.spokenDuration((canonical * units.distanceUnit.toCanonical(1.0)).roundToInt())
        }

    fun withUnit(canonical: Double): String =
        when (kind) {
            ValueKind.WEIGHT, ValueKind.ESTIMATED_WEIGHT -> {
                val words =
                    if (units.weightUnit == WeightUnit.KG) {
                        R.plurals.record_spoken_kilograms
                    } else {
                        R.plurals.record_spoken_pounds
                    }
                measure(words, units.weightUnit.fromCanonical(canonical), bare(canonical))
            }

            ValueKind.REPS -> {
                val reps = canonical.roundToInt()
                resources.getQuantityString(R.plurals.workout_reps, reps, reps)
            }

            ValueKind.DURATION -> {
                bare(canonical)
            }

            ValueKind.DISTANCE -> {
                val words =
                    when {
                        inMetres -> R.plurals.record_spoken_metres
                        units.distanceUnit == DistanceUnit.KM -> R.plurals.record_spoken_kilometres
                        else -> R.plurals.record_spoken_miles
                    }
                measure(words, distance(canonical), bare(canonical))
            }

            ValueKind.PACE -> {
                val phrase =
                    if (units.distanceUnit == DistanceUnit.KM) {
                        R.string.record_spoken_pace_per_kilometre
                    } else {
                        R.string.record_spoken_pace_per_mile
                    }
                resources.getString(phrase, bare(canonical))
            }
        }

    private val digits get() = if (kind == ValueKind.WEIGHT || kind == ValueKind.DISTANCE) 2 else 1

    private fun distance(metres: Double) = if (inMetres) metres else units.distanceUnit.fromCanonical(metres)

    private fun number(
        value: Double,
        maxFractionDigits: Int,
    ): String = formatNumber(BigDecimal.valueOf(value), locale, maxFractionDigits)

    private fun measure(
        @PluralsRes words: Int,
        value: Double,
        number: String,
    ): String = resources.getQuantityString(words, if (value == 1.0) 1 else 2, number)
}
