package dk.rohden.denz.domain.format

import java.math.BigDecimal
import java.text.DecimalFormatSymbols
import java.util.Locale

const val MAX_DECIMAL_INPUT_LENGTH = 32

enum class DecimalRejection { Empty, TooLong, Malformed, OutOfRange, TooPrecise }

sealed interface DecimalParseResult {
    data class Valid(
        val value: BigDecimal,
    ) : DecimalParseResult

    data class Rejected(
        val reason: DecimalRejection,
    ) : DecimalParseResult
}

private const val DOT = '.'
private const val COMMA = ','

fun parseDecimal(
    input: String,
    locale: Locale,
    range: ClosedRange<BigDecimal>,
    maxFractionDigits: Int,
): DecimalParseResult =
    when {
        input.length > MAX_DECIMAL_INPUT_LENGTH -> reject(DecimalRejection.TooLong)
        input.isBlank() -> reject(DecimalRejection.Empty)
        else -> parseTrimmed(input.trim(), locale, range, maxFractionDigits)
    }

private fun parseTrimmed(
    text: String,
    locale: Locale,
    range: ClosedRange<BigDecimal>,
    maxFractionDigits: Int,
): DecimalParseResult {
    val value =
        strictDecimalOrNull(text, acceptedDecimalSeparators(locale)) ?: return reject(DecimalRejection.Malformed)
    return when {
        value !in range -> reject(DecimalRejection.OutOfRange)
        value.stripTrailingZeros().scale() > maxFractionDigits -> reject(DecimalRejection.TooPrecise)
        else -> DecimalParseResult.Valid(value)
    }
}

private fun strictDecimalOrNull(
    text: String,
    separators: String,
): BigDecimal? {
    val grammar = Regex("""-?\d+(?:[${Regex.escape(separators)}]\d+)?""")
    if (!grammar.matches(text)) return null
    return BigDecimal(text.map { if (it in separators) DOT else it }.joinToString(""))
}

private fun reject(reason: DecimalRejection) = DecimalParseResult.Rejected(reason)

private fun acceptedDecimalSeparators(locale: Locale): String {
    val localeSeparator = DecimalFormatSymbols.getInstance(locale).decimalSeparator
    return if (localeSeparator == COMMA) "$COMMA$DOT" else localeSeparator.toString()
}
