package dk.rohden.denz.domain.exercise

import dk.rohden.denz.domain.exercise.WeightConvention.Known

enum class BetterDirection {
    HIGHER,
    LOWER,
}

/** How an entered weight is read under each convention. All weights are in kilograms. */
object LoadRules {
    fun weightEntered(convention: Known): Boolean = convention != Known.BODYWEIGHT

    /** Null when the bodyweight is needed and not known. */
    fun load(
        convention: Known,
        entered: Double,
        bodyweight: Double?,
    ): Double? =
        when (convention) {
            Known.TOTAL_INCL_BAR, Known.SINGLE, Known.STACK -> entered
            Known.PER_HAND -> 2 * entered
            Known.BODYWEIGHT -> bodyweight
            Known.WEIGHTED -> bodyweight?.plus(entered)
            Known.ASSISTED -> bodyweight?.minus(entered)
        }

    fun betterDirection(convention: Known): BetterDirection =
        if (convention == Known.ASSISTED) BetterDirection.LOWER else BetterDirection.HIGHER

    fun nextHarder(
        convention: Known,
        value: Double,
        step: Double,
    ): Double =
        when (betterDirection(convention)) {
            BetterDirection.HIGHER -> value + step
            BetterDirection.LOWER -> (value - step).coerceAtLeast(0.0)
        }
}
