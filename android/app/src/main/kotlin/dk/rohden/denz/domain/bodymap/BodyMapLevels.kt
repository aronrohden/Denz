package dk.rohden.denz.domain.bodymap

/** The emphasis of every region. Held as one bit per region, which Compose can tell is immutable. */
@ConsistentCopyVisibility
data class BodyMapLevels private constructor(
    private val light: Long,
    private val medium: Long,
    private val strong: Long,
) {
    operator fun get(region: BodyRegion): Emphasis =
        when {
            strong and region.bit != 0L -> Emphasis.STRONG
            medium and region.bit != 0L -> Emphasis.MEDIUM
            light and region.bit != 0L -> Emphasis.LIGHT
            else -> Emphasis.NONE
        }

    companion object {
        /** [levels] holds the emphasis by default key. Where two keys share a region, the strongest wins. */
        fun from(levels: Map<String, Emphasis>): BodyMapLevels {
            var light = 0L
            var medium = 0L
            var strong = 0L
            levels.forEach { (key, emphasis) ->
                MuscleRegions.of(key).forEach { region ->
                    when (emphasis) {
                        Emphasis.STRONG -> strong = strong or region.bit
                        Emphasis.MEDIUM -> medium = medium or region.bit
                        Emphasis.LIGHT -> light = light or region.bit
                        Emphasis.NONE -> Unit
                    }
                }
            }
            medium = medium and strong.inv()
            return BodyMapLevels(light and (medium or strong).inv(), medium, strong)
        }

        private val BodyRegion.bit: Long get() = 1L shl ordinal
    }
}
