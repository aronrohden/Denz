package dk.rohden.denz.domain.gym

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isBetween
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.units.WeightUnit
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

private const val CASES = 200
private const val STEPS_PER_CASE = 50

class WeightProfileTest {
    private val dumbbell = setup(WeightConvention.Known.PER_HAND, "equipment.dumbbell", 2.0)
    private val machine = setup(WeightConvention.Known.STACK, "equipment.machine", 5.0)
    private val barbell = setup(WeightConvention.Known.TOTAL_INCL_BAR, "equipment.barbell", 2.5)

    private fun setup(
        convention: WeightConvention,
        key: String,
        increment: Double?,
    ) = WeightSetup(convention, key, increment, WeightUnit.KG)

    private fun dumbbells() = weightProfileOf(dumbbell.copy(range = WeightRange(2.0, 40.0, 2.0)))

    @Test
    fun aRangeGivesFromAndEveryStepUpToTo() {
        assertThat(dumbbells().availableWeights()).containsExactly(*(1..20).map { it * 2.0 }.toTypedArray())
    }

    @Test
    fun aRangeEndsAtTheLastStepNotAboveTo() {
        val profile = weightProfileOf(dumbbell.copy(range = WeightRange(5.0, 12.0, 3.0)))

        assertThat(profile.availableWeights()).containsExactly(5.0, 8.0, 11.0)
    }

    @Test
    fun aLimitedPlateSetGivesTheBarAndTwiceEveryCombination() {
        val plates = listOf(Plate(20.0, 2), Plate(10.0, 1), Plate(5.0, 1), Plate(2.5, 1))

        val weights = weightProfileOf(barbell.copy(plates = plates)).availableWeights()

        assertThat(weights.first()).isEqualTo(20.0)
        assertThat(weights.last()).isEqualTo(135.0)
        assertThat(25.0 in weights && 130.0 in weights).isTrue()
    }

    @Test
    fun aPlateSetHeavierThanTheBoundEndsAtTheBoundPerSide() {
        val profile = weightProfileOf(barbell.copy(barWeightKg = 20.0, plates = listOf(Plate(50.0, 6))))

        assertThat(profile.availableWeights().last()).isEqualTo(520.0)
        val highest = (profile as WeightProfile.Bar).plates(520.0)
        assertThat(highest).isEqualTo(PlateResult.Exact(PlateLoad(520.0, List(5) { 50.0 })))
    }

    @Test
    fun aStepWithinARange() {
        assertThat(dumbbells().stepUp(20.0)).isEqualTo(22.0)
        assertThat(dumbbells().stepDown(20.0)).isEqualTo(18.0)
    }

    @Test
    fun aWeightBetweenTwoStepsToTheNearestOnEachSide() {
        assertThat(dumbbells().stepUp(23.0)).isEqualTo(24.0)
        assertThat(dumbbells().stepDown(23.0)).isEqualTo(22.0)
    }

    @Test
    fun thereIsNoStepBeyondTheEnds() {
        val stack = weightProfileOf(machine.copy(range = WeightRange(5.0, 100.0, 5.0)))

        assertThat(stack.stepUp(100.0)).isNull()
        assertThat(stack.stepDown(100.0)).isEqualTo(95.0)
        assertThat(stack.stepDown(5.0)).isNull()
        assertThat(stack.stepDown(0.0)).isNull()
        assertThat(stack.stepUp(0.0)).isEqualTo(5.0)
        assertThat(stack.stepDown(400.0)).isEqualTo(100.0)
    }

    @Test
    fun aWeightWithinHalfAGramIsThatWeight() {
        assertThat(dumbbells().stepUp(19.9996)).isEqualTo(22.0)
        assertThat(dumbbells().stepDown(20.0004)).isEqualTo(18.0)
        assertThat(dumbbells().stepUp(19.999)).isEqualTo(20.0)
    }

    @Test
    fun anLbRangeStepsThroughCleanPounds() {
        val unit = WeightUnit.LB
        val range = WeightRange(unit.toCanonical(5.0), unit.toCanonical(100.0), unit.toCanonical(5.0))
        val profile = weightProfileOf(dumbbell.copy(unit = unit, range = range))

        assertThat(profile.availableWeights().map { (unit.fromCanonical(it) * 100).roundToInt() / 100.0 })
            .containsExactly(*(1..20).map { it * 5.0 }.toTypedArray())
        assertThat(unit.fromCanonical(checkNotNull(profile.stepUp(unit.toCanonical(95.0)))))
            .isBetween(99.999, 100.001)
        assertThat(profile.stepUp(unit.toCanonical(100.0))).isNull()
    }

    @Test
    fun withoutGymDetailAStepIsTheDefaultIncrement() {
        val profile = weightProfileOf(dumbbell)

        assertThat(profile.stepUp(20.0)).isEqualTo(22.0)
        assertThat(profile.stepDown(20.0)).isEqualTo(18.0)
        assertThat(profile.stepUp(23.0)).isEqualTo(25.0)
        assertThat(profile.stepDown(2.0)).isEqualTo(0.0)
        assertThat(profile.stepDown(1.0)).isNull()
        assertThat(profile.availableWeights().take(3)).containsExactly(2.0, 4.0, 6.0)
        assertThat(profile.availableWeights().last()).isEqualTo(500.0)
    }

    @Test
    fun withoutAnIncrementThereIsNoStep() {
        val band = weightProfileOf(setup(WeightConvention.Known.ASSISTED, "equipment.resistance_band", null))

        assertThat(band).isEqualTo(WeightProfile.Free)
        assertThat(band.stepUp(20.0)).isNull()
        assertThat(band.stepDown(20.0)).isNull()
        assertThat(band.availableWeights()).isEmpty()
    }

    @Test
    fun aBarbellWithUnlimitedPlatesStepsByTheSmallestPair() {
        val profile = weightProfileOf(barbell)

        assertThat(profile.stepUp(60.0)).isEqualTo(62.5)
        assertThat(profile.stepDown(60.0)).isEqualTo(57.5)
        assertThat(profile.stepDown(20.0)).isNull()
    }

    @Test
    fun anLbBarbellStepsByFivePounds() {
        val unit = WeightUnit.LB
        val bar = unit.toCanonical(45.0)
        val profile = weightProfileOf(barbell.copy(unit = unit, barWeightKg = bar))

        val up = checkNotNull(profile.stepUp(unit.toCanonical(135.0)))

        assertThat(unit.fromCanonical(up)).isBetween(139.999, 140.001)
    }

    @Test
    fun storedDetailThatBreaksTheRulesIsAbsent() {
        listOf(
            WeightRange(2.0, 40.0, 0.0),
            WeightRange(2.0, 40.0, 1e-9),
            WeightRange(40.0, 2.0, 2.0),
            WeightRange(2.0, 900.0, 2.0),
            WeightRange(Double.NaN, 40.0, 2.0),
        ).forEach {
            assertThat(weightProfileOf(dumbbell.copy(range = it))).isEqualTo(WeightProfile.Increment(2.0))
        }
        listOf(0.0, -1.0, 1e-9, Double.NaN, 1e9).forEach {
            assertThat(weightProfileOf(dumbbell.copy(defaultIncrementKg = it))).isEqualTo(WeightProfile.Free)
        }
        val bar = weightProfileOf(barbell.copy(barWeightKg = 400.0)) as WeightProfile.Bar
        assertThat(bar.barKg).isEqualTo(20.0)
    }

    @Test
    fun theRangeOfAnotherKindOfEquipmentIsIgnored() {
        val range = WeightRange(2.0, 40.0, 2.0)
        val bodyweight = setup(WeightConvention.Known.WEIGHTED, "equipment.dip_belt", 2.5)

        assertThat(weightProfileOf(bodyweight.copy(range = range))).isEqualTo(WeightProfile.Increment(2.5))
        assertThat(weightProfileOf(barbell.copy(range = range))).isInstanceOf<WeightProfile.Bar>()
    }

    @Test
    fun aWeightThatIsNotANumberHasNoStep() {
        listOf(dumbbells(), weightProfileOf(dumbbell), weightProfileOf(barbell)).forEach { profile ->
            listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY).forEach {
                assertThat(profile.stepUp(it)).isNull()
                assertThat(profile.stepDown(it)).isNull()
            }
        }
    }

    @Test
    fun everyStepOfAGeneratedProfileIsTheNextAvailableWeight() {
        val random = Random(1)
        repeat(CASES) { case ->
            val unit = WeightUnit.entries[case % 2]

            fun entered(max: Int) = unit.toCanonical(random.nextInt(1, max) / 4.0)
            val from = entered(200)
            val profile =
                if (case % 4 < 2) {
                    val range = WeightRange(from, from + entered(800), entered(80))
                    weightProfileOf(dumbbell.copy(unit = unit, range = range))
                } else {
                    val plates = List(random.nextInt(0, 6)) { Plate(entered(180), random.nextInt(1, 5)) }
                    weightProfileOf(barbell.copy(unit = unit, plates = plates.takeIf { case % 8 < 6 }))
                }
            val weights = profile.availableWeights()
            repeat(STEPS_PER_CASE) {
                // Half of the starts are on the grid and half between two weights of it.
                val start = if (it % 2 == 0) weights.random(random) else random.nextDouble(-10.0, weights.last() + 10.0)

                assertNextWeight(profile.stepUp(start), weights.firstOrNull { w -> w > start + 0.0005 }, weights)
                assertNextWeight(profile.stepDown(start), weights.lastOrNull { w -> w < start - 0.0005 }, weights)
            }
        }
    }

    @Test
    fun aStepFromAnAvailableWeightOfTheFallbackIsAvailable() {
        WeightUnit.entries.forEach { unit ->
            val step = unit.toCanonical(5.0)
            val profile = weightProfileOf(dumbbell.copy(unit = unit, defaultIncrementKg = step))
            val weights = profile.availableWeights()
            weights.dropLast(1).drop(1).forEach { weight ->
                listOf(profile.stepUp(weight), profile.stepDown(weight)).forEach { next ->
                    assertThat(weights.any { abs(it - checkNotNull(next)) <= 0.0005 }).isTrue()
                }
            }
        }
    }

    private fun assertNextWeight(
        step: Double?,
        expected: Double?,
        weights: List<Double>,
    ) {
        assertThat(step).isEqualTo(expected)
        if (expected != null) assertThat(weights.firstOrNull { it == step }).isNotNull()
    }
}
