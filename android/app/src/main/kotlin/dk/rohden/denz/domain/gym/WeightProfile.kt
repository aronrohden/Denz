package dk.rohden.denz.domain.gym

import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.exercise.isValidIncrementKg
import dk.rohden.denz.domain.units.WeightUnit
import kotlin.math.floor

/** Weights closer than this are the same weight. */
const val WEIGHT_TOLERANCE_KG = 0.0005

private const val MAX_INCREMENT_WEIGHT_KG = 500.0

/**
 * The weights one equipment type can be used with at one gym. Every lookup answers, and steps are null where there is
 * no further weight in that direction.
 */
sealed interface WeightProfile {
    /** Ascending. */
    fun availableWeights(): List<Double>

    fun stepUp(fromKg: Double): Double? {
        if (!fromKg.isFinite()) return null
        val weights = availableWeights()
        return weights.getOrNull(weights.firstIndexFrom(fromKg + WEIGHT_TOLERANCE_KG))
    }

    fun stepDown(fromKg: Double): Double? {
        if (!fromKg.isFinite()) return null
        val weights = availableWeights()
        return weights.getOrNull(weights.firstIndexFrom(fromKg - WEIGHT_TOLERANCE_KG) - 1)
    }

    data class Range(
        val range: WeightRange,
    ) : WeightProfile {
        private val weights by lazy {
            val steps = floor((range.toKg - range.fromKg + WEIGHT_TOLERANCE_KG) / range.stepKg).toInt()
            List(steps + 1) { range.fromKg + it * range.stepKg }
        }

        override fun availableWeights(): List<Double> = weights
    }

    data class Bar(
        val barKg: Double,
        val plates: PlateSet,
    ) : WeightProfile {
        private val solver = PlateSolver(barKg, plates)

        override fun availableWeights(): List<Double> = solver.totalsKg

        fun plates(targetKg: Double): PlateResult = solver.solve(targetKg)
    }

    /** Without gym detail there is no grid, so a step is relative to the weight it starts from. */
    data class Increment(
        val stepKg: Double,
    ) : WeightProfile {
        private val weights by lazy {
            List(floor((MAX_INCREMENT_WEIGHT_KG + WEIGHT_TOLERANCE_KG) / stepKg).toInt()) { (it + 1) * stepKg }
        }

        override fun availableWeights(): List<Double> = weights

        override fun stepUp(fromKg: Double): Double? = notBelowZero(fromKg + stepKg)

        override fun stepDown(fromKg: Double): Double? = notBelowZero(fromKg - stepKg)

        private fun notBelowZero(kilograms: Double): Double? =
            kilograms.takeIf { it.isFinite() && it >= -WEIGHT_TOLERANCE_KG }?.coerceAtLeast(0.0)
    }

    data object Free : WeightProfile {
        override fun availableWeights(): List<Double> = emptyList()
    }
}

/** What a profile is built from: the equipment type and what the gym says about it, as stored. */
data class WeightSetup(
    val convention: WeightConvention,
    val equipmentDefaultKey: String?,
    val defaultIncrementKg: Double?,
    val unit: WeightUnit,
    val range: WeightRange? = null,
    val barWeightKg: Double? = null,
    /** Null where the gym has unlimited plates. */
    val plates: List<Plate>? = null,
)

/** Stored values that break the rules count as absent. */
fun weightProfileOf(setup: WeightSetup): WeightProfile {
    val kind = detailKindOf(setup.convention)
    if (kind == DetailKind.BAR) {
        return WeightProfile.Bar(
            barKg = validBarWeightKg(setup.barWeightKg) ?: defaultBarWeightKg(setup.equipmentDefaultKey),
            plates = setup.plates?.let { PlateSet.Limited(it) } ?: PlateSet.Unlimited(setup.unit),
        )
    }
    val range =
        setup.range
            ?.takeIf { kind == DetailKind.RANGE }
            ?.let { validRange(it.fromKg, it.toKg, it.stepKg) }
    val increment = setup.defaultIncrementKg?.takeIf { isValidIncrementKg(it) && it >= SMALLEST_STEP_KG }
    return when {
        range != null -> WeightProfile.Range(range)
        increment != null -> WeightProfile.Increment(increment)
        else -> WeightProfile.Free
    }
}

/** The position of the first of these ascending weights that is at least [kilograms]. */
internal fun List<Double>.firstIndexFrom(kilograms: Double): Int {
    val index = binarySearch(kilograms)
    return if (index >= 0) index else -index - 1
}
