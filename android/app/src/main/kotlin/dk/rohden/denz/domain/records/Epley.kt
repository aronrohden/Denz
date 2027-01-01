package dk.rohden.denz.domain.records

private const val REPS_DIVISOR = 30.0

object Epley {
    /** The estimated one-rep max; one rep estimates its own weight. */
    fun oneRepMax(
        weightKg: Double,
        reps: Int,
    ): Double = if (reps == 1) weightKg else weightKg * (1 + reps / REPS_DIVISOR)
}
