package dk.rohden.denz.domain.program

import dk.rohden.denz.domain.exercise.COOLDOWN_SECONDS
import dk.rohden.denz.domain.exercise.COOLDOWN_STEP_SECONDS
import dk.rohden.denz.domain.format.DecimalParseResult
import dk.rohden.denz.domain.format.parseDecimal
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitInputResult
import dk.rohden.denz.domain.units.WeightUnit
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

val REPS = 1..1_000
val REPEAT_COUNT = 2..99
val GAP_DAYS = 0..90
val SET_TIME_SECONDS = 1..86_400
val TIME_OF_DAY_MINUTES = 0..1_439

internal const val MAX_WEIGHT_KG = 1_000.0
internal const val MAX_DISTANCE_M = 1_000_000.0
const val WEIGHT_FRACTION_DIGITS = 2
const val DISTANCE_FRACTION_DIGITS = 3
private const val SECONDS_PER_MINUTE = 60

private val HOURS_MINUTES_SECONDS = Regex("""(\d{1,2}):([0-5]\d):([0-5]\d)""")
private val MINUTES_SECONDS = Regex("""(\d{1,4}):([0-5]\d)""")

fun parseReps(
    input: String,
    locale: Locale,
): DecimalParseResult = parseDecimal(input, locale, REPS.first.toBigDecimal()..REPS.last.toBigDecimal(), 0)

/** The largest weight that can be entered in [unit]. */
fun maxWeight(unit: WeightUnit): BigDecimal = unit.fromCanonical(MAX_WEIGHT_KG).roundedDown(WEIGHT_FRACTION_DIGITS)

fun parseWeight(
    input: String,
    unit: WeightUnit,
    locale: Locale,
): UnitInputResult = unit.parseToCanonical(input, locale, BigDecimal.ZERO..maxWeight(unit), WEIGHT_FRACTION_DIGITS)

/** The smallest distance that can be entered, in either unit. */
val MIN_DISTANCE: BigDecimal = BigDecimal.ONE.movePointLeft(DISTANCE_FRACTION_DIGITS)

/** The longest distance that can be entered in [unit]. */
fun maxDistance(unit: DistanceUnit): BigDecimal =
    unit.fromCanonical(MAX_DISTANCE_M).roundedDown(DISTANCE_FRACTION_DIGITS)

fun parseDistance(
    input: String,
    unit: DistanceUnit,
    locale: Locale,
): UnitInputResult = unit.parseToCanonical(input, locale, MIN_DISTANCE..maxDistance(unit), DISTANCE_FRACTION_DIGITS)

/** The seconds of a typed "m:ss" or "h:mm:ss", or null when it is something else or out of range. */
fun parseSetTime(text: String): Int? {
    val typed = text.trim()
    val parts = (HOURS_MINUTES_SECONDS.matchEntire(typed) ?: MINUTES_SECONDS.matchEntire(typed))?.groupValues
    val seconds =
        parts?.drop(1)?.fold(0) { total, part -> total * SECONDS_PER_MINUTE + part.toInt() } ?: return null
    return seconds.takeIf { it in SET_TIME_SECONDS }
}

fun isValidCooldown(seconds: Int): Boolean = seconds in COOLDOWN_SECONDS && seconds % COOLDOWN_STEP_SECONDS == 0

private fun Double.roundedDown(fractionDigits: Int): BigDecimal =
    BigDecimal.valueOf(this).setScale(fractionDigits, RoundingMode.DOWN)
