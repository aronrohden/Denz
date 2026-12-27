package dk.rohden.denz.domain.gym

import assertk.assertThat
import assertk.assertions.isLessThan
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.units.WeightUnit
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

private const val QUERIES = 1_000
private const val RUNS = 21

// Design Performance: a query under 1 ms and a plate table under 10 ms. The median leaves out pauses of the machine.
private val QUERIES_BOUND = QUERIES.milliseconds
private val TABLE_BOUND = 10.milliseconds
private val FRAME = 16.milliseconds

// A hostile set is only bounded, not fast; it is built in the background.
private val HOSTILE_BOUND = 5.seconds

class GymLookupTimingTest {
    private val fullRack =
        PlateSet.Limited(listOf(25.0, 20.0, 15.0, 10.0, 5.0, 2.5, 1.25).map { Plate(it, PLATE_PAIRS.last) })
    private val sets = listOf(fullRack) + WeightUnit.entries.map { PlateSet.Unlimited(it) }

    private fun median(block: () -> Unit): Duration = List(RUNS) { measureTime(block) }.sorted()[RUNS / 2]

    @Test
    fun aThousandStepAndPlateQueriesStayWithinTheirBound() {
        val range =
            weightProfileOf(
                WeightSetup(
                    WeightConvention.Known.PER_HAND,
                    "equipment.dumbbell",
                    2.0,
                    WeightUnit.KG,
                    range = WeightRange(2.0, 40.0, 2.0),
                ),
            )
        sets.forEach { set ->
            val bar = WeightProfile.Bar(20.0, set)

            val time =
                median {
                    repeat(QUERIES) {
                        val weight = it * 0.3
                        range.stepUp(weight)
                        bar.stepUp(weight)
                        bar.stepDown(weight)
                        bar.plates(weight)
                    }
                }

            println("$QUERIES step and plate queries, $set: $time")
            assertThat(time).isLessThan(QUERIES_BOUND)
        }
    }

    @Test
    fun aPlateTableIsBuiltWithinItsBound() {
        sets.forEach { set ->
            val time = median { PlateSolver(20.0, set) }

            println("Plate table, $set: $time")
            assertThat(time).isLessThan(TABLE_BOUND)
        }
    }

    @Test
    fun supportForTwentyGymsAndFiftyTypesIsReadyWithinOneFrame() {
        val equipment = (1..50).map { SupportEquipment("type-$it", "Equipment type ${51 - it}", null) }
        val gyms = (1..20).map { SupportGym("gym-$it", "Gym ${21 - it}", it == 7, everythingAvailable = false) }
        val required = equipment.map { it.id }.toSet()
        val everyOther = required.filterIndexed { i, _ -> i % 2 == 0 }.toSet()
        val inventories = gyms.associate { it.id to everyOther }

        val time = median { supportFor(required, gyms, inventories, equipment) }

        println("Support, ${gyms.size} gyms and ${equipment.size} types: $time")
        assertThat(time).isLessThan(FRAME)
    }

    @Test
    fun aHostilePlateSetIsStillBounded() {
        val plates = (1..MAX_PLATE_WEIGHTS).map { Plate(MAX_PLATE_KG - it * 0.001 * 7, PLATE_PAIRS.last) }
        val tiny = (1..MAX_PLATE_WEIGHTS).map { Plate(it * 0.001 + 0.63, PLATE_PAIRS.last) }

        listOf(plates, tiny).forEach {
            val time = measureTime { PlateSolver(20.0, PlateSet.Limited(it)) }

            println("Hostile plate table: $time")
            assertThat(time).isLessThan(HOSTILE_BOUND)
        }
    }
}
