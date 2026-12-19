package dk.rohden.denz.domain.units

import dk.rohden.denz.domain.format.DecimalParseResult
import dk.rohden.denz.domain.format.DecimalRejection
import dk.rohden.denz.domain.format.formatNumber
import dk.rohden.denz.domain.format.parseDecimal
import java.math.BigDecimal
import java.util.Locale

private const val KILOGRAMS_PER_POUND = 0.45359237
private const val METRES_PER_KILOMETRE = 1000.0
private const val METRES_PER_MILE = 1609.344

enum class WeightUnit(
    val code: String,
    private val kilogramsPerUnit: Double,
) {
    KG("kg", 1.0),
    LB("lb", KILOGRAMS_PER_POUND),
    ;

    fun toCanonical(displayValue: Double): Double = displayValue * kilogramsPerUnit

    fun fromCanonical(kilograms: Double): Double = kilograms / kilogramsPerUnit

    fun format(
        canonicalKilograms: Double,
        locale: Locale,
        maxFractionDigits: Int,
    ): String = formatNumber(BigDecimal.valueOf(fromCanonical(canonicalKilograms)), locale, maxFractionDigits)

    fun parseToCanonical(
        input: String,
        locale: Locale,
        displayRange: ClosedRange<BigDecimal>,
        maxFractionDigits: Int,
    ): UnitInputResult =
        parseInputToCanonical(
            input = input,
            locale = locale,
            displayRange = displayRange,
            maxFractionDigits = maxFractionDigits,
            canonicalFactor = kilogramsPerUnit,
        )
}

enum class DistanceUnit(
    val code: String,
    private val metresPerUnit: Double,
) {
    KM("km", METRES_PER_KILOMETRE),
    MI("mi", METRES_PER_MILE),
    ;

    fun toCanonical(displayValue: Double): Double = displayValue * metresPerUnit

    fun fromCanonical(metres: Double): Double = metres / metresPerUnit

    fun format(
        canonicalMetres: Double,
        locale: Locale,
        maxFractionDigits: Int,
    ): String = formatNumber(BigDecimal.valueOf(fromCanonical(canonicalMetres)), locale, maxFractionDigits)

    fun parseToCanonical(
        input: String,
        locale: Locale,
        displayRange: ClosedRange<BigDecimal>,
        maxFractionDigits: Int,
    ): UnitInputResult =
        parseInputToCanonical(
            input = input,
            locale = locale,
            displayRange = displayRange,
            maxFractionDigits = maxFractionDigits,
            canonicalFactor = metresPerUnit,
        )
}

data class UnitDefaults(
    val weightUnit: WeightUnit,
    val distanceUnit: DistanceUnit,
)

sealed interface UnitInputResult {
    data class Valid(
        val canonicalValue: Double,
    ) : UnitInputResult

    data class Rejected(
        val reason: DecimalRejection,
    ) : UnitInputResult
}

fun defaultUnitsFor(countryCode: String?): UnitDefaults =
    when (countryCode?.uppercase(Locale.ROOT)) {
        "US", "LR", "MM" -> UnitDefaults(WeightUnit.LB, DistanceUnit.MI)
        "GB" -> UnitDefaults(WeightUnit.KG, DistanceUnit.MI)
        else -> UnitDefaults(WeightUnit.KG, DistanceUnit.KM)
    }

private fun parseInputToCanonical(
    input: String,
    locale: Locale,
    displayRange: ClosedRange<BigDecimal>,
    maxFractionDigits: Int,
    canonicalFactor: Double,
): UnitInputResult =
    when (val result = parseDecimal(input, locale, displayRange, maxFractionDigits)) {
        is DecimalParseResult.Valid -> {
            UnitInputResult.Valid(result.value.multiply(BigDecimal.valueOf(canonicalFactor)).toDouble())
        }

        is DecimalParseResult.Rejected -> {
            UnitInputResult.Rejected(result.reason)
        }
    }
