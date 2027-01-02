package dk.rohden.denz.domain.bodymap

/** Where the default muscle groups are on the body map. A group the user made has no region. */
object MuscleRegions {
    private val byDefaultKey: Map<String, Set<BodyRegion>> =
        mapOf(
            "muscle.abs" to setOf(BodyRegion.ABS),
            "muscle.abductors" to setOf(BodyRegion.OUTER_HIPS_FRONT, BodyRegion.OUTER_HIPS_BACK),
            "muscle.adductors" to setOf(BodyRegion.INNER_THIGHS),
            "muscle.biceps" to setOf(BodyRegion.BICEPS),
            "muscle.calves" to setOf(BodyRegion.CALVES),
            "muscle.chest" to setOf(BodyRegion.CHEST),
            "muscle.forearms" to setOf(BodyRegion.FOREARMS_FRONT, BodyRegion.FOREARMS_BACK),
            "muscle.front_delts" to setOf(BodyRegion.FRONT_DELTS),
            "muscle.glutes" to setOf(BodyRegion.GLUTES),
            "muscle.hamstrings" to setOf(BodyRegion.HAMSTRINGS),
            "muscle.lats" to setOf(BodyRegion.LATS),
            "muscle.lower_back" to setOf(BodyRegion.LOWER_BACK),
            "muscle.neck" to setOf(BodyRegion.NECK_FRONT, BodyRegion.NECK_BACK),
            "muscle.obliques" to setOf(BodyRegion.OBLIQUES),
            "muscle.quads" to setOf(BodyRegion.QUADS),
            "muscle.rear_delts" to setOf(BodyRegion.REAR_DELTS),
            "muscle.side_delts" to setOf(BodyRegion.SIDE_DELTS_FRONT, BodyRegion.SIDE_DELTS_BACK),
            "muscle.traps" to setOf(BodyRegion.TRAPS),
            "muscle.triceps" to setOf(BodyRegion.TRICEPS),
            "muscle.upper_back" to setOf(BodyRegion.UPPER_BACK),
        )

    val defaultKeys: Set<String> get() = byDefaultKey.keys

    /** Empty for a null or unknown key. */
    fun of(defaultKey: String?): Set<BodyRegion> = byDefaultKey[defaultKey].orEmpty()
}
