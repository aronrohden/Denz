package dk.rohden.denz.domain.gym

import dk.rohden.denz.domain.exercise.isValidIncrementKg
import kotlin.math.roundToInt

const val MAX_RANGE_KG = 500.0
const val MAX_STEP_KG = 50.0
const val MAX_BAR_KG = 50.0
const val MAX_PLATE_KG = 50.0
const val MAX_PLATE_WEIGHTS = 20
val PLATE_PAIRS = 1..20

// Just under 0.01 lb, the smallest step that can be entered; a smaller one would give millions of weights.
internal const val SMALLEST_STEP_KG = 0.004

private const val GRAMS_PER_KILOGRAM = 1000
private const val DEFAULT_BAR_KG = 20.0
private const val EZ_BAR_KG = 10.0
private const val TRAP_BAR_KG = 25.0
private const val SMITH_BAR_KG = 15.0

data class WeightRange(
    val fromKg: Double,
    val toKg: Double,
    val stepKg: Double,
)

data class Plate(
    val weightKg: Double,
    val pairs: Int,
) {
    val grams: Int get() = plateGrams(weightKg)
}

/** Plates of the same weight in whole grams are the same plate. */
fun plateGrams(weightKg: Double): Int = (weightKg * GRAMS_PER_KILOGRAM).roundToInt()

/** Null unless all three are there and follow the rules; storage and sync can hold anything. */
fun validRange(
    fromKg: Double?,
    toKg: Double?,
    stepKg: Double?,
): WeightRange? {
    if (fromKg == null || toKg == null || stepKg == null) return null
    val valid =
        fromKg.isAboveZeroUpTo(MAX_RANGE_KG) &&
            toKg.isAboveZeroUpTo(MAX_RANGE_KG) &&
            stepKg >= SMALLEST_STEP_KG &&
            stepKg <= MAX_STEP_KG &&
            fromKg <= toKg
    return if (valid) WeightRange(fromKg, toKg, stepKg) else null
}

fun validBarWeightKg(kilograms: Double?): Double? = kilograms?.takeIf { it >= 0 && it <= MAX_BAR_KG }

fun defaultBarWeightKg(equipmentDefaultKey: String?): Double =
    when (equipmentDefaultKey) {
        "equipment.ez_bar" -> EZ_BAR_KG
        "equipment.trap_bar" -> TRAP_BAR_KG
        "equipment.smith_machine" -> SMITH_BAR_KG
        else -> DEFAULT_BAR_KG
    }

fun isValidPlateWeightKg(kilograms: Double): Boolean =
    kilograms.isAboveZeroUpTo(MAX_PLATE_KG) && plateGrams(kilograms) > 0

/** A default increment that gives weights, or null. */
fun usableIncrementKg(kilograms: Double?): Double? =
    kilograms?.takeIf { isValidIncrementKg(it) && it >= SMALLEST_STEP_KG }

/**
 * The plate set in [stored]: the valid plates with pairs, heaviest first, and never more than a gym can have. Sync can
 * bring a weight twice; it is listed once, with the most pairs.
 */
fun presentPlates(stored: List<Plate>): List<Plate> =
    stored
        .filter { it.pairs in PLATE_PAIRS && isValidPlateWeightKg(it.weightKg) }
        .sortedWith(
            compareByDescending<Plate> { it.grams }.thenByDescending { it.pairs }.thenByDescending { it.weightKg },
        ).distinctBy { it.grams }
        .take(MAX_PLATE_WEIGHTS)

private fun Double.isAboveZeroUpTo(max: Double) = this > 0 && this <= max
