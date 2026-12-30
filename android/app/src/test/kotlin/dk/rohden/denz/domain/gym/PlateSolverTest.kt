package dk.rohden.denz.domain.gym

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isBetween
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.domain.units.WeightUnit
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

private const val CASES = 300

class PlateSolverTest {
    private val unlimited = PlateSolver(20.0, PlateSet.Unlimited(WeightUnit.KG))
    private val home =
        PlateSolver(20.0, PlateSet.Limited(listOf(Plate(20.0, 2), Plate(10.0, 1), Plate(5.0, 1), Plate(2.5, 1))))

    private fun exact(
        solver: PlateSolver,
        targetKg: Double,
    ) = (solver.solve(targetKg) as PlateResult.Exact).load

    private fun nearest(
        solver: PlateSolver,
        targetKg: Double,
    ) = solver.solve(targetKg) as PlateResult.Nearest

    @Test
    fun anExactLoad() {
        assertThat(exact(unlimited, 100.0)).isEqualTo(PlateLoad(100.0, listOf(25.0, 15.0)))
    }

    @Test
    fun aTargetThatCannotBeLoadedGivesBothNeighbours() {
        val result = nearest(unlimited, 101.0)

        assertThat(result.lower).isEqualTo(PlateLoad(100.0, listOf(25.0, 15.0)))
        assertThat(result.higher).isEqualTo(PlateLoad(102.5, listOf(25.0, 15.0, 1.25)))
    }

    @Test
    fun beyondThePlateSetThereIsNoHigherTotal() {
        val result = nearest(home, 140.0)

        assertThat(result.lower).isEqualTo(PlateLoad(135.0, listOf(20.0, 20.0, 10.0, 5.0, 2.5)))
        assertThat(result.higher).isNull()
    }

    @Test
    fun belowTheBarTheBarAloneIsTheHigherTotal() {
        val result = nearest(unlimited, 15.0)

        assertThat(result.lower).isNull()
        assertThat(result.higher).isEqualTo(PlateLoad(20.0, emptyList()))
    }

    @Test
    fun theFewestPlatesAreUsed() {
        val plates = listOf(Plate(15.0, 1), Plate(10.0, 2), Plate(2.5, 2))
        val solver = PlateSolver(20.0, PlateSet.Limited(plates))

        assertThat(exact(solver, 60.0).perSideKg).containsExactly(10.0, 10.0)
    }

    @Test
    fun onATieTheHeavierPlatesAreUsed() {
        val plates = listOf(Plate(25.0, 1), Plate(20.0, 2), Plate(15.0, 1))
        val solver = PlateSolver(20.0, PlateSet.Limited(plates))

        assertThat(exact(solver, 100.0).perSideKg).containsExactly(25.0, 15.0)
    }

    @Test
    fun aTargetWithinHalfAGramIsExact() {
        assertThat(exact(unlimited, 100.0004).totalKg).isEqualTo(100.0)
        assertThat(exact(unlimited, 99.9996).totalKg).isEqualTo(100.0)
    }

    @Test
    fun theUnlimitedKgSetHasTheCommonKgPlates() {
        assertThat(exact(unlimited, 20.0 + 2 * 78.75).perSideKg).containsExactly(25.0, 25.0, 25.0, 2.5, 1.25)
        assertThat(exact(unlimited, 20.0 + 2 * 20.0).perSideKg).containsExactly(20.0)
        assertThat(unlimited.totalsKg.last()).isEqualTo(520.0)
    }

    @Test
    fun theUnlimitedLbSetHasTheCommonLbPlates() {
        val lb = WeightUnit.LB
        val solver = PlateSolver(lb.toCanonical(45.0), PlateSet.Unlimited(lb))

        fun perSide(total: Double) = exact(solver, lb.toCanonical(total)).perSideKg.map { lb.fromCanonical(it) }

        assertThat(perSide(135.0)).containsExactly(45.0)
        assertThat(perSide(115.0)).containsExactly(35.0)
        assertThat(perSide(95.0)).containsExactly(25.0)
        assertThat(perSide(75.0).map { Math.round(it) }).containsExactly(10L, 5L)
        assertThat(perSide(50.0).map { Math.round(it * 10) }).containsExactly(25L)
        assertThat(lb.fromCanonical(solver.totalsKg[1])).isBetween(49.999, 50.001)
    }

    @Test
    fun theSameWeightInLbIsListedOnce() {
        val lb = WeightUnit.LB
        val plates = listOf(Plate(lb.toCanonical(0.75), 3), Plate(lb.toCanonical(2.25), 1))
        val solver = PlateSolver(0.0, PlateSet.Limited(plates))

        assertThat(solver.totalsKg.zipWithNext().all { (lower, higher) -> higher - lower > 0.0005 }).isTrue()
        assertThat(exact(solver, lb.toCanonical(4.5)).perSideKg).containsExactly(lb.toCanonical(2.25))
    }

    @Test
    fun aPlateSetWithoutPlatesLoadsOnlyTheBar() {
        val solver = PlateSolver(20.0, PlateSet.Limited(listOf(Plate(20.0, 0), Plate(Double.NaN, 2))))

        assertThat(solver.totalsKg).containsExactly(20.0)
        assertThat(nearest(solver, 60.0).lower).isEqualTo(PlateLoad(20.0, emptyList()))
    }

    @Test
    fun moreThanTwentyPlatesAreCutToTheTwentyHeaviest() {
        val solver = PlateSolver(20.0, PlateSet.Limited((1..25).map { Plate(it / 2.0, 1) }))

        assertThat(solver.totalsKg[1]).isEqualTo(26.0)
        assertThat(solver.totalsKg.last()).isEqualTo(20.0 + (6..25).sum())
    }

    // The timeouts guard against bad data that would hang the app; the speed bounds are in GymLookupTimingTest.
    @Test(timeout = 5_000)
    fun aHostilePlateSetStaysWithinTheBoundPerSide() {
        val plates = (1..MAX_PLATE_WEIGHTS).map { Plate(MAX_PLATE_KG - it * 0.001 * 7, PLATE_PAIRS.last) }

        val solver = PlateSolver(20.0, PlateSet.Limited(plates))

        assertThat(solver.totalsKg.last()).isBetween(20.0, 520.0)
    }

    @Test(timeout = 5_000)
    fun aHostileSetOfTinyPlatesStillFinishes() {
        val plates = (1..MAX_PLATE_WEIGHTS).map { Plate(it * 0.001 + 0.63, PLATE_PAIRS.last) }

        val solver = PlateSolver(20.0, PlateSet.Limited(plates))

        assertThat(solver.totalsKg.last()).isBetween(20.0, 520.0)
    }

    @Test
    fun aTargetThatIsNotANumberGivesNoLoad() {
        listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY).forEach {
            assertThat(unlimited.solve(it)).isEqualTo(PlateResult.Nearest(lower = null, higher = null))
        }
        assertThat(nearest(unlimited, -5.0).higher?.perSideKg.orEmpty()).isEmpty()
    }

    @Test
    fun generatedLoadsAddUpAndAreTheBestOfEveryCombination() {
        val random = Random(2)
        repeat(CASES) { case ->
            val unit = WeightUnit.entries[case % 2]
            val bar = unit.toCanonical(random.nextInt(0, 46).toDouble())
            val plates =
                List(random.nextInt(1, 5)) { random.nextInt(1, 21) * 2.5 }
                    .distinct()
                    .map { Plate(unit.toCanonical(it), random.nextInt(1, 4)) }
            val solver = PlateSolver(bar, PlateSet.Limited(plates))
            val every = combinations(plates.sortedByDescending { it.weightKg })
            val target = bar + random.nextDouble(-5.0, 2 * every.maxOf { it.sum() } + 5.0)
            val results =
                when (val result = solver.solve(if (case % 4 < 2) target else solver.totalsKg.random(random))) {
                    is PlateResult.Exact -> listOf(result.load)
                    is PlateResult.Nearest -> listOfNotNull(result.lower, result.higher)
                }

            results.forEach { load ->
                assertThat(abs(load.totalKg - bar - 2 * load.perSideKg.sum()) <= 0.0005).isTrue()
                val same = every.filter { abs(bar + 2 * it.sum() - load.totalKg) <= 0.0005 }
                val best = same.minWith(compareBy<List<Double>> { it.size }.then(heaviestFirst))
                assertThat(load.perSideKg).isEqualTo(best)
            }
        }
    }

    /** Every way to load one side, each heaviest first. */
    private fun combinations(plates: List<Plate>): List<List<Double>> =
        plates.fold(listOf(emptyList())) { sides, plate ->
            sides.flatMap { side -> (0..plate.pairs).map { side + List(it) { plate.weightKg } } }
        }

    private val heaviestFirst =
        Comparator<List<Double>> { first, second ->
            first.indices.firstOrNull { first[it] != second[it] }?.let { second[it].compareTo(first[it]) } ?: 0
        }
}
