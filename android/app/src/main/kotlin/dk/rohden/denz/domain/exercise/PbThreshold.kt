package dk.rohden.denz.domain.exercise

import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitInputResult
import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Locale

val PB_MIN_REPS = 1..50
const val DEFAULT_PB_MIN_REPS = 1
const val PB_DISTANCE_FRACTION_DIGITS = 3
private const val MAX_PB_DISTANCE = 1000L

// The smallest step above 0 that can be entered.
private val MIN_PB_DISTANCE = BigDecimal.ONE.movePointLeft(PB_DISTANCE_FRACTION_DIGITS)

/** What a set must reach to count towards a personal record. */
sealed interface PbThreshold {
    data class MinReps(
        val reps: Int,
        val followsDefault: Boolean,
    ) : PbThreshold

    /** No [metres] stands for any distance, which is the default. */
    data class MinDistance(
        val metres: Double?,
    ) : PbThreshold
}

/** Null when [trackingType] has no threshold. A stored value outside the range counts as not set. */
fun effectivePbThreshold(
    trackingType: TrackingType,
    ownReps: Int?,
    ownDistanceM: Double?,
    defaultReps: Int,
): PbThreshold? =
    when ((trackingType as? TrackingType.Known)?.pbThreshold) {
        PbThresholdKind.MIN_REPS -> {
            val own = ownReps?.takeIf { it in PB_MIN_REPS }
            PbThreshold.MinReps(own ?: defaultReps, followsDefault = own == null)
        }

        PbThresholdKind.MIN_DISTANCE -> {
            PbThreshold.MinDistance(ownDistanceM?.takeIf(::isValidPbDistanceM))
        }

        PbThresholdKind.NONE, null -> {
            null
        }
    }

/** What can be entered: more than 0 and at most 1000 km or mi. */
fun pbDistanceRange(): ClosedRange<BigDecimal> = MIN_PB_DISTANCE..BigDecimal.valueOf(MAX_PB_DISTANCE)

/** The entered distance in metres, or why it cannot be used. */
fun parsePbDistance(
    input: String,
    locale: Locale,
    unit: DistanceUnit,
): UnitInputResult = unit.parseToCanonical(input, locale, pbDistanceRange(), PB_DISTANCE_FRACTION_DIGITS)

/** The longest distance is that of the longest unit, as another device may use miles. */
fun isValidPbDistanceM(metres: Double): Boolean =
    metres > 0 && metres <= DistanceUnit.MI.toCanonical(MAX_PB_DISTANCE.toDouble())

/** The distance as text to edit. Grouping is left out, because the parser does not read it. */
fun pbDistanceEntryText(
    metres: Double,
    locale: Locale,
    unit: DistanceUnit,
): String {
    val format = NumberFormat.getNumberInstance(locale)
    format.maximumFractionDigits = PB_DISTANCE_FRACTION_DIGITS
    format.isGroupingUsed = false
    return format.format(unit.fromCanonical(metres))
}
