package dk.rohden.denz.domain.gym

import dk.rohden.denz.domain.format.DecimalRejection
import dk.rohden.denz.domain.units.UnitInputResult
import dk.rohden.denz.domain.units.WeightUnit
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale

const val GYM_WEIGHT_FRACTION_DIGITS = 2

// The smallest weight above 0 that can be entered.
private val SMALLEST_WEIGHT = BigDecimal.ONE.movePointLeft(GYM_WEIGHT_FRACTION_DIGITS)

fun rangeWeightBounds(unit: WeightUnit): ClosedRange<BigDecimal> = SMALLEST_WEIGHT..highest(MAX_RANGE_KG, unit)

fun stepBounds(unit: WeightUnit): ClosedRange<BigDecimal> = SMALLEST_WEIGHT..highest(MAX_STEP_KG, unit)

fun barWeightBounds(unit: WeightUnit): ClosedRange<BigDecimal> = BigDecimal.ZERO..highest(MAX_BAR_KG, unit)

fun plateWeightBounds(unit: WeightUnit): ClosedRange<BigDecimal> = SMALLEST_WEIGHT..highest(MAX_PLATE_KG, unit)

private fun highest(
    kilograms: Double,
    unit: WeightUnit,
): BigDecimal =
    BigDecimal.valueOf(unit.fromCanonical(kilograms)).setScale(GYM_WEIGHT_FRACTION_DIGITS, RoundingMode.FLOOR)

/** A stored weight as it is typed, which is without grouping. */
fun gymWeightEntryText(
    kilograms: Double,
    locale: Locale,
    unit: WeightUnit,
): String {
    val format = NumberFormat.getNumberInstance(locale)
    format.maximumFractionDigits = GYM_WEIGHT_FRACTION_DIGITS
    format.isGroupingUsed = false
    return format.format(unit.fromCanonical(kilograms))
}

sealed interface RangeInput {
    /** Nothing is entered, which is no range. */
    data object Empty : RangeInput

    data class Valid(
        val range: WeightRange,
    ) : RangeInput

    /** A field that cannot be used, or From above To. */
    data class Invalid(
        val fromAboveTo: Boolean,
    ) : RangeInput
}

/**
 * The range typed in [unit]; an empty From is the Step. A field that still shows its value in [stored] keeps exactly
 * that, so that editing one field in another unit does not round the others.
 */
fun parseRange(
    from: String,
    to: String,
    step: String,
    locale: Locale,
    unit: WeightUnit,
    stored: WeightRange? = null,
): RangeInput {
    if (from.isBlank() && to.isBlank() && step.isBlank()) return RangeInput.Empty

    val stepKg = unit.parseKeeping(step, locale, stepBounds(unit), stored?.stepKg)
    val toKg = unit.parseKeeping(to, locale, rangeWeightBounds(unit), stored?.toKg)
    val fromKg =
        if (from.isBlank()) {
            stepKg
        } else {
            unit.parseKeeping(from, locale, rangeWeightBounds(unit), stored?.fromKg)
        }
    val range = validRange(fromKg, toKg, stepKg)
    return if (range != null) {
        RangeInput.Valid(range)
    } else {
        RangeInput.Invalid(fromAboveTo = fromKg != null && toKg != null && fromKg > toKg)
    }
}

/** The kilograms of [input], or [storedKg] where the input is just that value as shown. */
private fun WeightUnit.parseKeeping(
    input: String,
    locale: Locale,
    bounds: ClosedRange<BigDecimal>,
    storedKg: Double?,
): Double? {
    val parsed = parseToCanonical(input, locale, bounds, GYM_WEIGHT_FRACTION_DIGITS)
    val kilograms = (parsed as? UnitInputResult.Valid)?.canonicalValue ?: return null
    val unchanged =
        storedKg != null &&
            gymWeightEntryText(storedKg, locale, this) == gymWeightEntryText(kilograms, locale, this)
    return if (unchanged) storedKg else kilograms
}

fun parseBarWeight(
    input: String,
    locale: Locale,
    unit: WeightUnit,
): UnitInputResult = unit.parseToCanonical(input, locale, barWeightBounds(unit), GYM_WEIGHT_FRACTION_DIGITS)

sealed interface PlateInput {
    data class Valid(
        val weightKg: Double,
    ) : PlateInput

    data class Rejected(
        val reason: DecimalRejection,
    ) : PlateInput

    data object Duplicate : PlateInput

    data object TooMany : PlateInput
}

/** A plate weight to add to [present], the gym's plate set. */
fun parsePlateWeight(
    input: String,
    locale: Locale,
    unit: WeightUnit,
    present: List<Plate>,
): PlateInput =
    when (
        val parsed = unit.parseToCanonical(input, locale, plateWeightBounds(unit), GYM_WEIGHT_FRACTION_DIGITS)
    ) {
        is UnitInputResult.Rejected -> {
            PlateInput.Rejected(parsed.reason)
        }

        is UnitInputResult.Valid -> {
            val grams = plateGrams(parsed.canonicalValue)
            when {
                present.any { it.grams == grams } -> PlateInput.Duplicate
                present.size >= MAX_PLATE_WEIGHTS -> PlateInput.TooMany
                else -> PlateInput.Valid(parsed.canonicalValue)
            }
        }
    }
