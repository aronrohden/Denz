package dk.rohden.denz.domain.comparison

import assertk.assertThat
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.domain.comparison.ComparisonKind.DISTANCE
import dk.rohden.denz.domain.comparison.ComparisonKind.MASS
import org.junit.Test

class ComparisonChooserTest {
    private val car = ComparisonItem("small_car", MASS, 1_300.0)
    private val elephant = ComparisonItem("elephant", MASS, 6_000.0)
    private val pitch = ComparisonItem("football_pitch", DISTANCE, 105.0)
    private val few = listOf(car, elephant, pitch)
    private val seeds = List(200) { "workout-$it" }

    private fun choose(
        amount: Double,
        items: List<ComparisonItem> = few,
        seed: String = "workout",
    ) = ComparisonChooser.choose(amount, MASS, seed, items)

    @Test
    fun aCountFromTwoToTwentyIsPreferred() {
        // The elephant would be 1.4 times.
        seeds.forEach { assertThat(choose(8_450.0, seed = it)).isEqualTo(Comparison(car, 6.5)) }
    }

    @Test
    fun theSameWorkoutAndAmountGiveTheSameComparisonAndWorkoutsDiffer() {
        val chosen = seeds.map { ComparisonChooser.choose(8_450.0, MASS, it) }

        assertThat(seeds.map { ComparisonChooser.choose(8_450.0, MASS, it) }).isEqualTo(chosen)
        assertThat(chosen.map { it?.item?.id }.toSet())
            .containsExactlyInAnyOrder("grand_piano", "dairy_cow", "small_car")
    }

    @Test
    fun theEndsOfTheRangeArePreferred() {
        assertThat(choose(2_600.0, listOf(car))).isEqualTo(Comparison(car, 2.0))
        assertThat(choose(26_000.0, listOf(car))).isEqualTo(Comparison(car, 20.0))
    }

    @Test
    fun withoutAPreferredCountTheOneClosestToTheRangeIsTaken() {
        val heavy = ComparisonItem("blue_whale", MASS, 150_000.0)
        val light = ComparisonItem("swan", MASS, 10.0)

        // 750 swans against 0.05 whales, which is no count at all.
        assertThat(choose(7_500.0, listOf(light, heavy))).isEqualTo(Comparison(light, 750.0))
        // 1.5 cars is closer to two than 150 swans are to twenty.
        assertThat(choose(1_950.0, listOf(light, car))).isEqualTo(Comparison(car, 1.5))
    }

    @Test
    fun thereIsNoComparisonBelowTheLightestItem() {
        assertThat(ComparisonChooser.choose(9.9, MASS, "workout")).isNull()
        assertThat(ComparisonChooser.choose(104.0, DISTANCE, "workout")).isNull()
        assertThat(ComparisonChooser.choose(10.0, MASS, "workout")?.count).isEqualTo(1.0)
    }

    // Below the lightest and shortest of them, so no workout's comparison changed when the large items were added.
    @Test
    fun theItemsForAllTimeTotalsLeaveSmallerAmountsAsTheyWere() {
        val large = setOf("space_station", "eiffel_tower_iron", "to_the_moon")
        val earlier = ComparisonCatalogue.items.filterNot { it.id in large }

        listOf(MASS to 419_999.0, DISTANCE to 384_399_999.0).forEach { (kind, most) ->
            var amount = 1.0
            while (amount < most) {
                seeds.take(20).forEach { seed ->
                    assertThat(ComparisonChooser.choose(amount, kind, seed), "$amount")
                        .isEqualTo(ComparisonChooser.choose(amount, kind, seed, earlier))
                }
                amount *= 1.07
            }
        }
        assertThat(ComparisonChooser.choose(3_000_000.0, MASS, "fun")?.item?.id).isEqualTo("space_station")
    }

    @Test
    fun aDistanceIsComparedWithDistancesOnly() {
        assertThat(ComparisonChooser.choose(1_050.0, DISTANCE, "workout", few)).isEqualTo(Comparison(pitch, 10.0))
    }

    @Test
    fun countsBelowTenHaveOneFractionDigitAndLargerOnesNone() {
        assertThat(Comparison(car, 6.5).fractionDigits).isEqualTo(1)
        assertThat(Comparison(car, 9.99).fractionDigits).isEqualTo(1)
        assertThat(Comparison(car, 10.0).fractionDigits).isEqualTo(0)
    }
}
