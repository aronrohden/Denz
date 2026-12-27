package dk.rohden.denz.domain.program

import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.format.formatNumber
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import java.math.BigDecimal
import java.util.Locale
import kotlin.math.roundToLong

private const val WEIGHT_DIGITS = 2
private const val DISTANCE_DIGITS = 3
private const val SECONDS_PER_MINUTE = 60
private const val SECONDS_PER_HOUR = 3_600
private const val METRES_PER_KILOMETRE = 1_000
private const val MISSING = "–"

/** The user's way of reading numbers. */
data class SummaryUnits(
    val locale: Locale,
    val weight: WeightUnit,
    val distance: DistanceUnit,
)

enum class DistanceLabel { METRES, KILOMETRES, MILES }

data class SummaryDistance(
    val value: String,
    val label: DistanceLabel,
)

/** The conventions that are named after a weight, as they change what it means. */
enum class WeightSuffix { PER_HAND, ASSISTANCE }

data class SummaryWeight(
    val value: String,
    val unit: WeightUnit,
    val suffix: WeightSuffix?,
)

/**
 * The working sets of a block in one line. A target that no set plans is left out. When the sets [differ], [reps],
 * [time] and [distance] list them in order and the weight is a range.
 */
data class BlockSummary(
    val sets: Int,
    val differ: Boolean,
    val warmups: Int,
    val reps: String? = null,
    val weight: SummaryWeight? = null,
    val time: String? = null,
    val distance: SummaryDistance? = null,
    /** True where the weight is what is done, as in carrying, and not what is added to the repetitions. */
    val weightFirst: Boolean = false,
) {
    companion object {
        fun of(
            block: Block,
            units: SummaryUnits,
        ): BlockSummary {
            val working = block.sets.filter { it.kind == SetKind.Known.WORKING }
            val targets = working.map { listOf(it.reps, it.weightKg, it.durationSeconds, it.distanceM) }
            val differ = targets.distinct().size > 1
            val counts = BlockSummary(working.size, differ, block.sets.count { it.kind == SetKind.Known.WARMUP })
            val metrics = (block.exercise?.trackingType as? TrackingType.Known)?.metrics ?: return counts
            val convention = block.effectiveOption?.convention
            val weighted = metrics.weight && convention != WeightConvention.Known.BODYWEIGHT
            val times = working.map { set -> set.durationSeconds?.let(::formatSetTime) }
            return counts.copy(
                reps = listed(working.map { it.reps?.toString() }, differ).takeIf { metrics.reps },
                weight =
                    if (weighted) {
                        weight(working.mapNotNull { it.weightKg }, convention, differ, units)
                    } else {
                        null
                    },
                time = listed(times, differ).takeIf { metrics.time },
                distance = if (metrics.distance) distance(working.map { it.distanceM }, differ, units) else null,
                weightFirst = !metrics.reps,
            )
        }

        private fun listed(
            values: List<String?>,
            differ: Boolean,
        ): String? =
            when {
                values.all { it == null } -> null
                differ -> values.joinToString("/") { it ?: MISSING }
                else -> values.first()
            }

        private fun weight(
            kilograms: List<Double>,
            convention: WeightConvention?,
            differ: Boolean,
            units: SummaryUnits,
        ): SummaryWeight? {
            // A range leaves out what is outside the rules.
            val values = if (differ) kilograms.filter(::isStoredWeight) else kilograms.take(1)
            if (values.isEmpty()) return null
            val low = units.weight.format(values.min(), units.locale, WEIGHT_DIGITS)
            val high = units.weight.format(values.max(), units.locale, WEIGHT_DIGITS)
            val suffix =
                when (convention) {
                    WeightConvention.Known.PER_HAND -> WeightSuffix.PER_HAND
                    WeightConvention.Known.ASSISTED -> WeightSuffix.ASSISTANCE
                    else -> null
                }
            return SummaryWeight(if (low == high) low else "$low–$high", units.weight, suffix)
        }

        private fun distance(
            metres: List<Double?>,
            differ: Boolean,
            units: SummaryUnits,
        ): SummaryDistance? {
            val planned = metres.filterNotNull()
            if (planned.isEmpty()) return null
            val label =
                when {
                    units.distance == DistanceUnit.MI -> DistanceLabel.MILES
                    planned.max() < METRES_PER_KILOMETRE -> DistanceLabel.METRES
                    else -> DistanceLabel.KILOMETRES
                }
            val shown =
                metres.map {
                    when {
                        it == null -> {
                            null
                        }

                        label == DistanceLabel.METRES -> {
                            formatNumber(BigDecimal.valueOf(it), units.locale, WEIGHT_DIGITS)
                        }

                        else -> {
                            units.distance.format(it, units.locale, DISTANCE_DIGITS)
                        }
                    }
                }
            return listed(shown, differ)?.let { SummaryDistance(it, label) }
        }
    }
}

/** "0:45" or "1:02:05". */
fun formatSetTime(seconds: Double): String {
    val total = seconds.roundToLong()
    val hours = total / SECONDS_PER_HOUR
    val minutes = total % SECONDS_PER_HOUR / SECONDS_PER_MINUTE
    val rest = (total % SECONDS_PER_MINUTE).toString().padStart(2, '0')
    return if (hours > 0) "$hours:${minutes.toString().padStart(2, '0')}:$rest" else "$minutes:$rest"
}
