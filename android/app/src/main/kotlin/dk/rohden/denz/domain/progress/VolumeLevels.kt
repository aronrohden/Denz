package dk.rohden.denz.domain.progress

import dk.rohden.denz.domain.bodymap.Emphasis

/** Thirds of the most trained muscle group's volume. A group with sets but no volume is low. */
object VolumeLevels {
    private const val LEVELS = 3
    private const val STRONG_ABOVE = 2

    fun of(muscles: List<MuscleVolume>): Map<String, Emphasis> {
        val max = muscles.maxOfOrNull { it.volumeKg } ?: 0.0
        return muscles.associate { it.muscle.id to level(it.volumeKg, max) }
    }

    private fun level(
        volume: Double,
        max: Double,
    ): Emphasis =
        when {
            volume * LEVELS > max * STRONG_ABOVE -> Emphasis.STRONG
            volume * LEVELS > max -> Emphasis.MEDIUM
            else -> Emphasis.LIGHT
        }
}
