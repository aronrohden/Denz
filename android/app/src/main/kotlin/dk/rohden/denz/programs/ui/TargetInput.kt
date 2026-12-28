package dk.rohden.denz.programs.ui

import androidx.compose.runtime.Immutable
import dk.rohden.denz.domain.format.DecimalParseResult
import dk.rohden.denz.domain.format.DecimalRejection
import dk.rohden.denz.domain.program.DISTANCE_FRACTION_DIGITS
import dk.rohden.denz.domain.program.MIN_DISTANCE
import dk.rohden.denz.domain.program.PlanSet
import dk.rohden.denz.domain.program.REPS
import dk.rohden.denz.domain.program.SummaryUnits
import dk.rohden.denz.domain.program.TargetField
import dk.rohden.denz.domain.program.WEIGHT_FRACTION_DIGITS
import dk.rohden.denz.domain.program.formatSetTime
import dk.rohden.denz.domain.program.maxDistance
import dk.rohden.denz.domain.program.maxWeight
import dk.rohden.denz.domain.program.parseDistance
import dk.rohden.denz.domain.program.parseReps
import dk.rohden.denz.domain.program.parseSetTime
import dk.rohden.denz.domain.program.parseWeight
import dk.rohden.denz.domain.units.UnitInputResult
import java.math.BigDecimal

/** Why a typed target is not stored. */
@Immutable
sealed interface TargetError {
    data class Number(
        val error: InlineError,
    ) : TargetError

    data object Time : TargetError
}

internal sealed interface TargetInput {
    /** Null plans nothing. */
    data class Valid(
        val value: Double?,
    ) : TargetInput

    data class Invalid(
        val error: TargetError,
    ) : TargetInput
}

internal fun parseTarget(
    field: TargetField,
    text: String,
    units: SummaryUnits,
): TargetInput {
    if (text.isBlank()) return TargetInput.Valid(null)
    return when (field) {
        TargetField.REPS -> {
            reps(text, units)
        }

        TargetField.WEIGHT -> {
            converted(
                parseWeight(text, units.weight, units.locale),
                BigDecimal.ZERO..maxWeight(units.weight),
                WEIGHT_FRACTION_DIGITS,
            )
        }

        TargetField.DISTANCE -> {
            converted(
                parseDistance(text, units.distance, units.locale),
                MIN_DISTANCE..maxDistance(units.distance),
                DISTANCE_FRACTION_DIGITS,
            )
        }

        TargetField.DURATION, TargetField.COOLDOWN -> {
            parseSetTime(text)?.let { TargetInput.Valid(it.toDouble()) } ?: TargetInput.Invalid(TargetError.Time)
        }
    }
}

private fun reps(
    text: String,
    units: SummaryUnits,
): TargetInput =
    when (val result = parseReps(text, units.locale)) {
        is DecimalParseResult.Valid -> {
            TargetInput.Valid(result.value.toDouble())
        }

        is DecimalParseResult.Rejected -> {
            rejected(result.reason, REPS.first.toBigDecimal()..REPS.last.toBigDecimal(), 0)
        }
    }

private fun converted(
    result: UnitInputResult,
    range: ClosedRange<BigDecimal>,
    fractionDigits: Int,
): TargetInput =
    when (result) {
        is UnitInputResult.Valid -> TargetInput.Valid(result.canonicalValue)
        is UnitInputResult.Rejected -> rejected(result.reason, range, fractionDigits)
    }

private fun rejected(
    reason: DecimalRejection,
    range: ClosedRange<BigDecimal>,
    fractionDigits: Int,
) = TargetInput.Invalid(TargetError.Number(InlineError(reason, range.start, range.endInclusive, fractionDigits)))

/** The stored target as its field shows it. */
internal fun targetText(
    field: TargetField,
    set: PlanSet,
    units: SummaryUnits,
): String {
    val value = field.get(set) ?: return ""
    return when (field) {
        TargetField.REPS -> {
            set.reps.toString()
        }

        TargetField.WEIGHT -> {
            units.weight
                .fromCanonical(value)
                .rounded()
                .typed(units.locale)
        }

        TargetField.DISTANCE -> {
            units.distance
                .fromCanonical(value)
                .rounded(DISTANCE_FRACTION_DIGITS)
                .typed(units.locale)
        }

        TargetField.DURATION, TargetField.COOLDOWN -> {
            formatSetTime(value)
        }
    }
}
