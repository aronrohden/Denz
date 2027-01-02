package dk.rohden.denz.domain.comparison

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThanOrEqualTo
import dk.rohden.denz.domain.comparison.ComparisonKind.DISTANCE
import dk.rohden.denz.domain.comparison.ComparisonKind.MASS
import org.junit.Test

/** The catalogue with where each value comes from, reviewed by the owner. A change here changes both. */
class ComparisonCatalogueTest {
    private data class Sourced(
        val item: ComparisonItem,
        val source: String,
    )

    private fun mass(
        id: String,
        kilograms: Double,
        source: String,
    ) = Sourced(ComparisonItem(id, MASS, kilograms), source)

    private fun distance(
        id: String,
        metres: Double,
        source: String,
    ) = Sourced(ComparisonItem(id, DISTANCE, metres), source)

    private val sourced =
        listOf(
            // 9 to 11.5 kg.
            mass("swan", 10.0, "https://www.wildlifetrusts.org/wildlife-explorer/birds/waterfowl/mute-swan"),
            // Males weigh 65 to 75 lb.
            mass("golden_retriever", 30.0, "https://www.akc.org/dog-breeds/golden-retriever/"),
            // Wild males weigh up to 113 kg and females rarely reach 104 kg.
            mass("giant_panda", 100.0, "https://nationalzoo.si.edu/animals/giant-panda"),
            // Model D, 480 to 483 kg.
            mass("grand_piano", 480.0, "https://www.steinway.com/pianos/steinway/grand/model-d"),
            // A mature Holstein cow weighs about 1,500 lb.
            mass("dairy_cow", 680.0, "https://holsteinusa.com/pdf/fact_sheet_cattle.pdf"),
            // A Volkswagen Golf weighs 2,939 lb.
            mass(
                "small_car",
                1_300.0,
                "https://media.vw.com/assets/documents/original/11411-2020GolfTechSpecsFINAL.pdf",
            ),
            // Male African savanna elephants weigh up to 6 tonnes on average.
            mass("elephant", 6_000.0, "https://www.wwf.org.uk/learn/wildlife/african-elephants"),
            // New Routemaster, unladen.
            mass(
                "double_decker_bus",
                12_000.0,
                "https://foi.tfl.gov.uk/FOI-1423-2223/New%20Routemaster%20Technical%20Specification%20FOI.pdf",
            ),
            // Boeing 737-800, operating empty weight 41,413 kg.
            mass("passenger_jet", 41_000.0, "https://www.boeing.com/content/dam/boeing/v2/airports/acaps/737_RevA.pdf"),
            // Up to 330,000 lb.
            mass("blue_whale", 150_000.0, "https://www.fisheries.noaa.gov/species/blue-whale"),
            // 925,335 lb, 419,725 kg, without visiting vehicles.
            mass(
                "space_station",
                420_000.0,
                "https://www.nasa.gov/international-space-station/space-station-facts-and-figures/",
            ),
            // The weight of the metal frame, 7,300 tonnes.
            mass("eiffel_tower_iron", 7_300_000.0, "https://www.toureiffel.paris/en/the-monument/key-figures"),
            distance(
                "football_pitch",
                105.0,
                "https://publications.fifa.com/de/football-stadiums-guidelines/technical-guideline/" +
                    "stadium-guidelines/pitch-dimensions-and-surrounding-areas",
            ),
            distance("running_track_lap", 400.0, "https://worldathletics.org/disciplines/sprints/400-metres"),
            distance(
                "eiffel_tower",
                330.0,
                "https://www.toureiffel.paris/en/news/history-and-culture/300-330-meters-story-towers-height",
            ),
            distance(
                "golden_gate_bridge",
                2_737.0,
                "https://www.goldengate.org/exhibits/facts-and-figures-about-the-bridge",
            ),
            distance("great_belt_east_bridge", 6_790.0, "https://storebaelt.dk/en/about-storebaelt/facts-history"),
            distance("marathon", 42_195.0, "https://worldathletics.org/disciplines/road-running/marathon"),
            distance("around_the_earth", 40_075_000.0, "https://education.nationalgeographic.org/resource/equator/"),
            // 384,400 km on average.
            distance("to_the_moon", 384_400_000.0, "https://science.nasa.gov/moon/facts/"),
        )

    @Test
    fun theCatalogueIsTheSourcedOne() {
        assertThat(ComparisonCatalogue.items).containsExactly(*sourced.map { it.item }.toTypedArray())
        assertThat(sourced.count { it.source.startsWith("https://") }).isEqualTo(sourced.size)
    }

    @Test
    fun thereAreEnoughOfEachKindWithDistinctIds() {
        val items = ComparisonCatalogue.items

        assertThat(items.count { it.kind == MASS }).isGreaterThanOrEqualTo(8)
        assertThat(items.count { it.kind == DISTANCE }).isGreaterThanOrEqualTo(6)
        assertThat(items.map { it.id }.toSet().size).isEqualTo(items.size)
    }
}
