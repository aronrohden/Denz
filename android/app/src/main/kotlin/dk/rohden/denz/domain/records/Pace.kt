package dk.rohden.denz.domain.records

object Pace {
    /** Lower is faster. */
    fun secondsPerMetre(
        durationSeconds: Double,
        distanceM: Double,
    ): Double = durationSeconds / distanceM
}
