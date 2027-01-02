package dk.rohden.denz.designsystem.chart

import android.content.res.Resources
import android.text.format.DateFormat
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.RegionalSettings
import dk.rohden.denz.designsystem.labelResourceId
import dk.rohden.denz.domain.format.formatNumber
import dk.rohden.denz.domain.program.formatSetTime
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.ValueKind
import dk.rohden.denz.domain.units.WeightUnit
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

private const val MONTH_DAY_SKELETON = "MMMd"
private const val MONTH_YEAR_SKELETON = "yMMM"
private const val DAYS_IN_YEAR = 365
private const val METRES_PER_KILOMETRE = 1000.0
private const val KILOGRAM_DIGITS = 2
private const val POUND_DIGITS = 1
private const val ESTIMATE_DIGITS = 1
private const val METRE_DIGITS = 2
private const val KILOMETRE_DIGITS = 3
private const val MILE_DIGITS = 2
private const val LARGE_FONT_SCALE = 1.5f
private const val VERTICAL_LABELS = 5
private const val VERTICAL_LABELS_LARGE_FONT = 3
private const val FLAT_SHARE = 0.1
private const val DECADE = 10.0
private val niceSteps = listOf(1.0, 2.0, 2.5, 5.0, 10.0)

/**
 * Numbers and dates of a chart in the region's form and the user's units. Values are drawn in the unit they are read
 * in, which [toDisplay] gives; [largest] is the largest canonical value, which tells metres from kilometres.
 */
class ChartAxisFormatters(
    private val resources: Resources,
    private val regional: RegionalSettings,
    private val kind: ValueKind,
    private val units: UnitDefaults,
    largest: Double,
) {
    private val inMetres =
        kind == ValueKind.DISTANCE && units.distanceUnit == DistanceUnit.KM && largest < METRES_PER_KILOMETRE

    fun toDisplay(canonical: Double): Double =
        when (kind) {
            ValueKind.WEIGHT, ValueKind.ESTIMATED_WEIGHT -> units.weightUnit.fromCanonical(canonical)
            ValueKind.REPS, ValueKind.DURATION -> canonical
            ValueKind.DISTANCE -> if (inMetres) canonical else units.distanceUnit.fromCanonical(canonical)
            ValueKind.PACE -> canonical * units.distanceUnit.toCanonical(1.0)
        }

    /** A value that [toDisplay] gave, with its unit. */
    fun axisLabel(display: Double): String =
        when (kind) {
            ValueKind.WEIGHT -> {
                measure(display, weightDigits, units.weightUnit.labelResourceId)
            }

            ValueKind.ESTIMATED_WEIGHT -> {
                measure(display, ESTIMATE_DIGITS, units.weightUnit.labelResourceId)
            }

            ValueKind.REPS -> {
                val reps = display.roundToInt()
                resources.getQuantityString(R.plurals.workout_reps, reps, reps)
            }

            ValueKind.DURATION -> {
                formatSetTime(display)
            }

            ValueKind.DISTANCE -> {
                if (inMetres) {
                    measure(display, METRE_DIGITS, R.string.unit_m)
                } else {
                    val digits = if (units.distanceUnit == DistanceUnit.KM) KILOMETRE_DIGITS else MILE_DIGITS
                    measure(display, digits, units.distanceUnit.labelResourceId)
                }
            }

            ValueKind.PACE -> {
                resources.getString(
                    R.string.record_pace,
                    formatSetTime(display),
                    resources.getString(units.distanceUnit.labelResourceId),
                )
            }
        }

    fun value(canonical: Double): String = axisLabel(toDisplay(canonical))

    fun date(date: LocalDate): String = format(date, regional.datePattern)

    /** Without the year where the chart spans less than one. */
    fun axisDate(
        date: LocalDate,
        spanDays: Long,
    ): String {
        val skeleton = if (spanDays >= DAYS_IN_YEAR) MONTH_YEAR_SKELETON else MONTH_DAY_SKELETON
        return format(date, DateFormat.getBestDateTimePattern(regional.locale, skeleton))
    }

    private val weightDigits get() = if (units.weightUnit == WeightUnit.KG) KILOGRAM_DIGITS else POUND_DIGITS

    private fun measure(
        value: Double,
        digits: Int,
        unit: Int,
    ): String =
        resources.getString(
            R.string.program_measure,
            formatNumber(BigDecimal.valueOf(value), regional.locale, digits),
            resources.getString(unit),
        )

    private fun format(
        date: LocalDate,
        pattern: String,
    ): String = DateTimeFormatter.ofPattern(pattern, regional.locale).format(date)
}

/** Fewer labels where text is large, so that they never run into each other. */
internal fun verticalLabelCount(fontScale: Float): Int =
    if (fontScale >= LARGE_FONT_SCALE) VERTICAL_LABELS_LARGE_FONT else VERTICAL_LABELS

/** The days from one date label to the next, so that labels of [labelWidth] fit in [width] with [gap] between. */
internal fun dateLabelSpacing(
    spanDays: Long,
    width: Float,
    labelWidth: Float,
    gap: Float,
): Int {
    val fitting = floor(width / (labelWidth + gap)).toInt().coerceAtLeast(1)
    return ceil(spanDays.toDouble() / fitting).toInt().coerceAtLeast(1)
}

/**
 * A range around [min] to [max] with round numbers at each of its [intervals] steps. It does not start at zero, and
 * never below it.
 */
internal fun fittedRange(
    min: Double,
    max: Double,
    intervals: Int,
    wholeNumbers: Boolean,
): ClosedFloatingPointRange<Double> {
    val flat = max - min <= 0.0
    val margin = if (flat) maxOf(abs(max) * FLAT_SHARE, 1.0) else 0.0
    val low = (min - margin).coerceAtLeast(0.0)
    val high = max + margin
    var magnitude = DECADE.pow(floor(log10((high - low) / intervals)))
    while (true) {
        for (nice in niceSteps) {
            val step = nice * magnitude
            if (wholeNumbers && step % 1.0 != 0.0) continue
            val start = floor(low / step) * step
            if (start + step * intervals >= high) return start..(start + step * intervals)
        }
        magnitude *= DECADE
    }
}
