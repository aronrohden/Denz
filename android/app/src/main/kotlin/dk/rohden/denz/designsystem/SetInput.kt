package dk.rohden.denz.designsystem

import androidx.compose.runtime.Immutable
import dk.rohden.denz.domain.format.DecimalParseResult
import dk.rohden.denz.domain.format.DecimalRejection
import dk.rohden.denz.domain.program.DISTANCE_FRACTION_DIGITS
import dk.rohden.denz.domain.program.MIN_DISTANCE
import dk.rohden.denz.domain.program.REPS
import dk.rohden.denz.domain.program.WEIGHT_FRACTION_DIGITS
import dk.rohden.denz.domain.program.formatSetTime
import dk.rohden.denz.domain.program.maxDistance
import dk.rohden.denz.domain.program.maxWeight
import dk.rohden.denz.domain.program.parseDistance
import dk.rohden.denz.domain.program.parseReps
import dk.rohden.denz.domain.program.parseSetTime
import dk.rohden.denz.domain.program.parseWeight
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.UnitInputResult
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.get
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormatSymbols
import java.util.Locale

/** A field whose typed text is not stored. */
@Immutable
data class SetDraft(
    val text: String,
    /** Null for a value that is waiting to be stored and for an empty field, which is only missing. */
    val error: SetInputError? = null,
    /** The typed value while it is waiting to be stored. */
    val value: Double? = null,
)

data class DraftKey(
    val setId: String,
    val field: SetField,
)

/** Why a typed value is not stored. */
@Immutable
sealed interface SetInputError {
    data class Number(
        val reason: DecimalRejection,
        val min: BigDecimal,
        val max: BigDecimal,
        val fractionDigits: Int,
    ) : SetInputError

    data object Time : SetInputError
}

internal sealed interface SetInput {
    /** Null for an empty field. */
    data class Valid(
        val value: Double?,
    ) : SetInput

    data class Invalid(
        val error: SetInputError,
    ) : SetInput
}

internal fun parseSetInput(
    field: SetField,
    text: String,
    units: UnitDefaults,
    locale: Locale,
): SetInput {
    if (text.isBlank()) return SetInput.Valid(null)
    return when (field) {
        SetField.REPS -> {
            when (val result = parseReps(text, locale)) {
                is DecimalParseResult.Valid -> {
                    SetInput.Valid(result.value.toDouble())
                }

                is DecimalParseResult.Rejected -> {
                    rejected(result.reason, REPS.first.toBigDecimal(), REPS.last.toBigDecimal(), 0)
                }
            }
        }

        SetField.WEIGHT -> {
            converted(
                parseWeight(text, units.weightUnit, locale),
                BigDecimal.ZERO,
                maxWeight(units.weightUnit),
                WEIGHT_FRACTION_DIGITS,
            )
        }

        SetField.DISTANCE -> {
            converted(
                parseDistance(text, units.distanceUnit, locale),
                MIN_DISTANCE,
                maxDistance(units.distanceUnit),
                DISTANCE_FRACTION_DIGITS,
            )
        }

        SetField.DURATION -> {
            parseSetTime(text)?.let { SetInput.Valid(it.toDouble()) } ?: SetInput.Invalid(SetInputError.Time)
        }
    }
}

/** A stored value as its field shows it, empty when there is none. */
internal fun setInputText(
    field: SetField,
    values: SetValues,
    units: UnitDefaults,
    locale: Locale,
): String {
    val value = values[field] ?: return ""
    return when (field) {
        SetField.REPS -> value.toInt().toString()
        SetField.WEIGHT -> units.weightUnit.fromCanonical(value).typed(WEIGHT_FRACTION_DIGITS, locale)
        SetField.DISTANCE -> units.distanceUnit.fromCanonical(value).typed(DISTANCE_FRACTION_DIGITS, locale)
        SetField.DURATION -> formatSetTime(value)
    }
}

/** A number as it is typed, without grouping, which the parser refuses. */
private fun Double.typed(
    fractionDigits: Int,
    locale: Locale,
): String =
    BigDecimal
        .valueOf(this)
        .setScale(fractionDigits, RoundingMode.HALF_UP)
        .stripTrailingZeros()
        .toPlainString()
        .replace('.', DecimalFormatSymbols.getInstance(locale).decimalSeparator)

private fun converted(
    result: UnitInputResult,
    min: BigDecimal,
    max: BigDecimal,
    fractionDigits: Int,
): SetInput =
    when (result) {
        is UnitInputResult.Valid -> SetInput.Valid(result.canonicalValue)
        is UnitInputResult.Rejected -> rejected(result.reason, min, max, fractionDigits)
    }

private fun rejected(
    reason: DecimalRejection,
    min: BigDecimal,
    max: BigDecimal,
    fractionDigits: Int,
) = SetInput.Invalid(SetInputError.Number(reason, min, max, fractionDigits))
