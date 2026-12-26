package dk.rohden.denz.domain.exercise

import dk.rohden.denz.domain.units.UnitInputResult
import dk.rohden.denz.domain.units.WeightUnit
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

private const val MAX_INCREMENT_KG = 50.0
const val INCREMENT_FRACTION_DIGITS = 2

// The smallest step above 0 that can be entered.
private val MIN_INCREMENT = BigDecimal.ONE.movePointLeft(INCREMENT_FRACTION_DIGITS)

/** What can be entered in [unit]: more than 0 and at most 50 kg, or the same in lb. */
fun incrementRange(unit: WeightUnit): ClosedRange<BigDecimal> =
    MIN_INCREMENT..BigDecimal
        .valueOf(unit.fromCanonical(MAX_INCREMENT_KG))
        .setScale(INCREMENT_FRACTION_DIGITS, RoundingMode.FLOOR)

/** The entered increment in kilograms, or why it cannot be used. */
fun parseIncrement(
    input: String,
    locale: Locale,
    unit: WeightUnit,
): UnitInputResult = unit.parseToCanonical(input, locale, incrementRange(unit), INCREMENT_FRACTION_DIGITS)

fun isValidIncrementKg(kilograms: Double): Boolean = kilograms > 0 && kilograms <= MAX_INCREMENT_KG
