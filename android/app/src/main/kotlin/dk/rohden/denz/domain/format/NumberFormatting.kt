package dk.rohden.denz.domain.format

import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Locale

private const val DEFAULT_MAX_FRACTION_DIGITS = 2

fun formatNumber(
    value: BigDecimal,
    locale: Locale,
    maxFractionDigits: Int = DEFAULT_MAX_FRACTION_DIGITS,
): String {
    val format = NumberFormat.getNumberInstance(locale)
    format.maximumFractionDigits = maxFractionDigits
    return format.format(value)
}
