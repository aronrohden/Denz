package dk.rohden.denz.domain.gym

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.hasSize
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.domain.exercise.WeightConvention
import org.junit.Test

class GymDetailTest {
    @Test
    fun theDefaultConventionDecidesTheDetail() {
        val kinds = WeightConvention.Known.entries.associateWith(::detailKindOf)

        assertThat(kinds.filterValues { it == DetailKind.BAR }.keys.toList())
            .containsExactly(WeightConvention.Known.TOTAL_INCL_BAR)
        assertThat(kinds.filterValues { it == DetailKind.RANGE }.keys.toList()).containsExactly(
            WeightConvention.Known.PER_HAND,
            WeightConvention.Known.SINGLE,
            WeightConvention.Known.STACK,
        )
        assertThat(detailKindOf(WeightConvention.Unknown("later"))).isEqualTo(DetailKind.AVAILABILITY_ONLY)
    }

    @Test
    fun aStoredRangeThatBreaksTheRulesIsAbsent() {
        listOf(
            validRange(null, 40.0, 2.0),
            validRange(2.0, null, 2.0),
            validRange(2.0, 40.0, null),
            validRange(2.0, 40.0, 0.0),
            validRange(2.0, 40.0, -2.0),
            validRange(2.0, 40.0, 50.1),
            validRange(0.0, 40.0, 2.0),
            validRange(41.0, 40.0, 2.0),
            validRange(2.0, 500.1, 2.0),
            validRange(Double.NaN, 40.0, 2.0),
            validRange(2.0, Double.POSITIVE_INFINITY, 2.0),
        ).forEach { assertThat(it).isNull() }
        assertThat(validRange(2.0, 40.0, 2.0)).isEqualTo(WeightRange(2.0, 40.0, 2.0))
    }

    @Test
    fun aStoredBarWeightThatBreaksTheRulesIsAbsent() {
        listOf(-0.1, 50.1, Double.NaN).forEach { assertThat(validBarWeightKg(it)).isNull() }
        assertThat(validBarWeightKg(0.0)).isEqualTo(0.0)
    }

    @Test
    fun theDefaultBarWeightFollowsTheType() {
        val weights =
            listOf("barbell", "ez_bar", "trap_bar", "smith_machine")
                .map { defaultBarWeightKg("equipment.$it") }

        assertThat(weights).containsExactly(20.0, 10.0, 25.0, 15.0)
        assertThat(defaultBarWeightKg(null)).isEqualTo(20.0)
    }

    @Test
    fun thePlateSetLeavesOutRemovedAndInvalidPlatesAndKeepsTheTwentyHeaviest() {
        val invalid = listOf(Plate(5.0, 0), Plate(10.0, 21), Plate(0.0, 1), Plate(60.0, 1), Plate(Double.NaN, 1))

        assertThat(presentPlates(invalid + Plate(2.5, 1) + Plate(20.0, 2)))
            .containsExactly(Plate(20.0, 2), Plate(2.5, 1))
        val many = presentPlates((1..25).map { Plate(it.toDouble(), 1) })
        assertThat(many).hasSize(20)
        assertThat(many.last()).isEqualTo(Plate(6.0, 1))
    }

    @Test
    fun aWeightThatSyncBroughtTwiceIsListedOnceWithTheMostPairs() {
        val rows = listOf(Plate(5.0, 1), Plate(5.0004, 3), Plate(5.0, 3), Plate(10.0, 1))

        listOf(rows, rows.reversed()).forEach {
            assertThat(presentPlates(it)).containsExactly(Plate(10.0, 1), Plate(5.0004, 3))
        }
        val many = presentPlates((1..21).flatMap { listOf(Plate(it.toDouble(), 1), Plate(it.toDouble(), 2)) })
        assertThat(many).containsExactly(*(21 downTo 2).map { Plate(it.toDouble(), 2) }.toTypedArray())
    }

    @Test
    fun anIncrementTooSmallToGiveWeightsIsNotUsed() {
        assertThat(usableIncrementKg(SMALLEST_STEP_KG)).isEqualTo(SMALLEST_STEP_KG)
        assertThat(usableIncrementKg(0.002)).isNull()
        assertThat(usableIncrementKg(null)).isNull()
    }
}
