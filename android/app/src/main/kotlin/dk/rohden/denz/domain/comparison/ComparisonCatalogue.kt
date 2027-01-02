package dk.rohden.denz.domain.comparison

enum class ComparisonKind { MASS, DISTANCE }

/** An everyday object of a known weight in kilograms, or a known distance in metres. */
data class ComparisonItem(
    val id: String,
    val kind: ComparisonKind,
    val amount: Double,
)

/** What volumes and distances are compared with. The source of each value is pinned in its test. */
object ComparisonCatalogue {
    val items: List<ComparisonItem> =
        listOf(
            mass("swan", 10.0),
            mass("golden_retriever", 30.0),
            mass("giant_panda", 100.0),
            mass("grand_piano", 480.0),
            mass("dairy_cow", 680.0),
            mass("small_car", 1_300.0),
            mass("elephant", 6_000.0),
            mass("double_decker_bus", 12_000.0),
            mass("passenger_jet", 41_000.0),
            mass("blue_whale", 150_000.0),
            mass("space_station", 420_000.0),
            mass("eiffel_tower_iron", 7_300_000.0),
            distance("football_pitch", 105.0),
            distance("running_track_lap", 400.0),
            distance("eiffel_tower", 330.0),
            distance("golden_gate_bridge", 2_737.0),
            distance("great_belt_east_bridge", 6_790.0),
            distance("marathon", 42_195.0),
            distance("around_the_earth", 40_075_000.0),
            distance("to_the_moon", 384_400_000.0),
        )

    private fun mass(
        id: String,
        kilograms: Double,
    ) = ComparisonItem(id, ComparisonKind.MASS, kilograms)

    private fun distance(
        id: String,
        metres: Double,
    ) = ComparisonItem(id, ComparisonKind.DISTANCE, metres)
}
