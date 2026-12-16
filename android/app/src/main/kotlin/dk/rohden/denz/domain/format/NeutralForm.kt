package dk.rohden.denz.domain.format

import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeParseException

private val neutralDecimalGrammar = Regex("""-?\d+(?:\.\d+)?""")

fun formatNeutral(value: BigDecimal): String = value.toPlainString()

fun formatNeutral(date: LocalDate): String = date.toString()

fun formatNeutral(instant: Instant): String = instant.toString()

fun parseNeutralDecimal(text: String): BigDecimal? = if (neutralDecimalGrammar.matches(text)) BigDecimal(text) else null

fun parseNeutralDate(text: String): LocalDate? = parseOrNull { LocalDate.parse(text) }

fun parseNeutralInstant(text: String): Instant? = parseOrNull { Instant.parse(text) }

private fun <T> parseOrNull(parse: () -> T): T? =
    try {
        parse()
    } catch (_: DateTimeParseException) {
        null
    }
