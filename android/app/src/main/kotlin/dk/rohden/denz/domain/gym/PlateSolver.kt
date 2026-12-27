package dk.rohden.denz.domain.gym

import dk.rohden.denz.domain.units.WeightUnit
import kotlin.math.min

private const val MAX_PER_SIDE_GRAMS = 250_000
private const val UNREACHABLE = Int.MAX_VALUE / 2

private val UNLIMITED_KG = listOf(25.0, 20.0, 15.0, 10.0, 5.0, 2.5, 1.25)
private val UNLIMITED_LB = listOf(45.0, 35.0, 25.0, 10.0, 5.0, 2.5)

/** The plates a bar can be loaded with. */
sealed interface PlateSet {
    data class Limited(
        val plates: List<Plate>,
    ) : PlateSet

    /** As many of each common plate of [unit] as are needed. */
    data class Unlimited(
        val unit: WeightUnit,
    ) : PlateSet
}

private fun PlateSet.usablePlates(): List<Plate> =
    when (this) {
        is PlateSet.Limited -> {
            presentPlates(plates)
        }

        is PlateSet.Unlimited -> {
            val weights = if (unit == WeightUnit.KG) UNLIMITED_KG else UNLIMITED_LB
            weights.map { unit.toCanonical(it) }.map { Plate(it, MAX_PER_SIDE_GRAMS / plateGrams(it)) }
        }
    }

/** A loadable total with the plates on each side, heaviest first. */
data class PlateLoad(
    val totalKg: Double,
    val perSideKg: List<Double>,
)

sealed interface PlateResult {
    data class Exact(
        val load: PlateLoad,
    ) : PlateResult

    data class Nearest(
        val lower: PlateLoad?,
        val higher: PlateLoad?,
    ) : PlateResult
}

/**
 * Every total that [barKg] and the plate set can make, each with the fewest plates and, on a tie, the heavier ones.
 * Sums per side are bounded to 250 kg, so that no stored plate set can exhaust memory or time.
 */
class PlateSolver(
    private val barKg: Double,
    plateSet: PlateSet,
) {
    // Lightest first, so that the plate being added is the heaviest so far and takes a tie.
    private val plates = plateSet.usablePlates().sortedBy { it.weightKg }

    // Sums are counted in the largest number of grams that divides every plate.
    private val gramsPerSum = plates.fold(0) { divisor, plate -> gcd(divisor, plate.grams) }.coerceAtLeast(1)
    private val sizes = IntArray(plates.size) { plates[it].grams / gramsPerSum }
    private val sumCount =
        1 + min(MAX_PER_SIDE_GRAMS / gramsPerSum, plates.indices.sumOf { sizes[it] * plates[it].pairs })

    /** For each plate and sum, how many of that plate the best load of it and the lighter ones takes. */
    private val taken = Array(plates.size) { ShortArray(sumCount) }
    private val sums: IntArray

    /** The loadable totals, ascending. */
    val totalsKg: List<Double>

    init {
        val table = loadableSums()
        sums = IntArray(table.size) { table[it].sum }
        totalsKg = table.map { it.totalKg }
    }

    fun solve(targetKg: Double): PlateResult {
        if (!targetKg.isFinite()) return PlateResult.Nearest(lower = null, higher = null)
        val index = totalsKg.firstIndexFrom(targetKg - WEIGHT_TOLERANCE_KG)
        val atOrAbove = loadAt(index)
        return if (atOrAbove != null && atOrAbove.totalKg <= targetKg + WEIGHT_TOLERANCE_KG) {
            PlateResult.Exact(atOrAbove)
        } else {
            PlateResult.Nearest(lower = loadAt(index - 1), higher = atOrAbove)
        }
    }

    private fun loadAt(index: Int): PlateLoad? =
        totalsKg.getOrNull(index)?.let { PlateLoad(it, perSideKg(sums[index])) }

    private fun perSideKg(sum: Int): List<Double> {
        var rest = sum
        return buildList {
            for (plate in plates.indices.reversed()) {
                val count = taken[plate][rest].toInt()
                repeat(count) { add(plates[plate].weightKg) }
                rest -= count * sizes[plate]
            }
        }
    }

    private class Load(
        val sum: Int,
        val totalKg: Double,
        val plateCount: Int,
    )

    private fun loadableSums(): List<Load> {
        val fewest = fewestPlates()
        val loads =
            (0 until sumCount)
                .filter { fewest[it] < UNREACHABLE }
                .map { Load(it, barKg + 2 * perSideKg(it).sum(), fewest[it]) }
                .sortedBy { it.totalKg }
        // Plates in lb are not whole grams, so two sums can be the same weight.
        val distinct = ArrayList<Load>(loads.size)
        loads.forEach { load ->
            val previous = distinct.lastOrNull()
            if (previous == null || load.totalKg - previous.totalKg > WEIGHT_TOLERANCE_KG) {
                distinct.add(load)
            } else if (load.isBetterThan(previous)) {
                distinct[distinct.lastIndex] = load
            }
        }
        return distinct
    }

    private fun fewestPlates(): IntArray {
        var fewest = IntArray(sumCount) { UNREACHABLE }.also { it[0] = 0 }
        plates.indices.forEach { plate ->
            val next = fewest.copyOf()
            for (count in 1..min(plates[plate].pairs, (sumCount - 1) / sizes[plate])) {
                val added = count * sizes[plate]
                for (sum in added until sumCount) {
                    val candidate = fewest[sum - added] + count
                    if (candidate <= next[sum]) {
                        next[sum] = candidate
                        taken[plate][sum] = count.toShort()
                    }
                }
            }
            fewest = next
        }
        return fewest
    }

    private fun Load.isBetterThan(other: Load): Boolean {
        if (plateCount != other.plateCount) return plateCount < other.plateCount
        val difference = perSideKg(sum).zip(perSideKg(other.sum)).firstOrNull { (mine, theirs) -> mine != theirs }
        return difference != null && difference.first > difference.second
    }
}

private tailrec fun gcd(
    first: Int,
    second: Int,
): Int = if (second == 0) first else gcd(second, first % second)
