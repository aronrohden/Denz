package dk.rohden.denz.domain.program

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.testing.plannedExercise
import org.junit.Test
import java.util.Locale

class BlockSummaryTest {
    private val danish = SummaryUnits(Locale.forLanguageTag("da-DK"), WeightUnit.KG, DistanceUnit.KM)
    private val american = SummaryUnits(Locale.US, WeightUnit.LB, DistanceUnit.MI)

    private fun set(
        id: String,
        reps: Int? = null,
        weight: Double? = null,
        seconds: Double? = null,
        metres: Double? = null,
        kind: SetKind = SetKind.Known.WORKING,
    ) = PlanSet(id, kind, reps, weight, seconds, metres, null, null)

    private fun block(
        type: TrackingType,
        vararg sets: PlanSet,
        convention: WeightConvention = WeightConvention.Known.TOTAL_INCL_BAR,
    ): Block {
        val exercise = plannedExercise("e", trackingType = type, convention = convention)
        return Block("b", "e", exercise, "e-option", "e-option", null, false, sets.toList())
    }

    private fun three(
        reps: Int? = null,
        weight: Double? = null,
        seconds: Double? = null,
        metres: Double? = null,
    ) = Array(3) { set("s$it", reps, weight, seconds, metres) }

    @Test
    fun equalSetsGiveTheirOneTargetAndCountTheWarmups() {
        val warmups = arrayOf(set("w1", 10, 20.0, kind = SetKind.Known.WARMUP), set("w2", kind = SetKind.Known.WARMUP))
        val block = block(TrackingType.Known.REPS_WEIGHT, *warmups, *three(8, 62.5))

        val summary = BlockSummary.of(block, danish)

        assertThat(summary)
            .isEqualTo(
                BlockSummary(
                    sets = 3,
                    differ = false,
                    warmups = 2,
                    reps = "8",
                    weight = SummaryWeight("62,5", WeightUnit.KG, null),
                ),
            )
    }

    @Test
    fun weightsAreShownInTheUnitAndRegionOfTheUser() {
        val block = block(TrackingType.Known.REPS_WEIGHT, *three(8, 62.5))

        assertThat(BlockSummary.of(block, american).weight)
            .isEqualTo(SummaryWeight("137.79", WeightUnit.LB, null))
        assertThat(BlockSummary.of(block, danish).weight?.value).isEqualTo("62,5")
    }

    @Test
    fun customisedSetsListTheRepsAndGiveTheWeightsAsARange() {
        val sets =
            arrayOf(set("a", 10, 60.0), set("b", 10, 65.0), set("c", 8, 65.0), set("d", 6, 70.0))

        val summary = BlockSummary.of(block(TrackingType.Known.REPS_WEIGHT, *sets), danish)

        assertThat(summary.differ).isTrue()
        assertThat(summary.sets).isEqualTo(4)
        assertThat(summary.reps).isEqualTo("10/10/8/6")
        assertThat(summary.weight?.value).isEqualTo("60–70")
    }

    @Test
    fun aMissingTargetIsLeftOut() {
        val reps = BlockSummary.of(block(TrackingType.Known.REPS_WEIGHT, *three(reps = 8)), danish)
        val none = BlockSummary.of(block(TrackingType.Known.REPS_WEIGHT, *three()), danish)

        assertThat(reps.reps).isEqualTo("8")
        assertThat(reps.weight).isNull()
        assertThat(none).isEqualTo(BlockSummary(sets = 3, differ = false, warmups = 0))
    }

    @Test
    fun repsAloneHaveNoWeight() {
        val summary = BlockSummary.of(block(TrackingType.Known.REPS, *three(reps = 12, weight = 5.0)), danish)

        assertThat(summary.reps).isEqualTo("12")
        assertThat(summary.weight).isNull()
    }

    @Test
    fun aDurationIsShownAsATime() {
        val summary = BlockSummary.of(block(TrackingType.Known.DURATION, *three(seconds = 45.0)), danish)

        assertThat(summary.time).isEqualTo("0:45")
        assertThat(summary.reps).isNull()
        assertThat(formatSetTime(3_725.0)).isEqualTo("1:02:05")
    }

    @Test
    fun aShortDistanceIsInMetresAndALongOneInTheUsersUnit() {
        val short = BlockSummary.of(block(TrackingType.Known.DISTANCE, *three(metres = 400.0)), danish)
        val long = BlockSummary.of(block(TrackingType.Known.DISTANCE, *three(metres = 5_000.0)), danish)
        val miles = BlockSummary.of(block(TrackingType.Known.DISTANCE, *three(metres = 1_609.344)), american)

        assertThat(short.distance).isEqualTo(SummaryDistance("400", DistanceLabel.METRES))
        assertThat(long.distance).isEqualTo(SummaryDistance("5", DistanceLabel.KILOMETRES))
        assertThat(miles.distance).isEqualTo(SummaryDistance("1", DistanceLabel.MILES))
    }

    @Test
    fun aDistanceWithATimeGivesBoth() {
        val block = block(TrackingType.Known.DISTANCE_DURATION, *three(seconds = 1_500.0, metres = 5_000.0))

        val summary = BlockSummary.of(block, danish)

        assertThat(summary.distance).isEqualTo(SummaryDistance("5", DistanceLabel.KILOMETRES))
        assertThat(summary.time).isEqualTo("25:00")
        assertThat(summary.weightFirst).isTrue()
    }

    @Test
    fun aCarryIsItsWeightAndDistance() {
        val block = block(TrackingType.Known.WEIGHT_DISTANCE, *three(weight = 20.0, metres = 40.0))

        val summary = BlockSummary.of(block, danish)

        assertThat(summary.weight?.value).isEqualTo("20")
        assertThat(summary.distance).isEqualTo(SummaryDistance("40", DistanceLabel.METRES))
        assertThat(summary.weightFirst).isTrue()
    }

    @Test
    fun theConventionNamesWhatTheWeightMeans() {
        fun suffix(convention: WeightConvention) =
            BlockSummary
                .of(block(TrackingType.Known.REPS_WEIGHT, *three(8, 20.0), convention = convention), danish)
                .weight

        assertThat(suffix(WeightConvention.Known.PER_HAND)?.suffix).isEqualTo(WeightSuffix.PER_HAND)
        assertThat(suffix(WeightConvention.Known.ASSISTED)?.suffix).isEqualTo(WeightSuffix.ASSISTANCE)
        assertThat(suffix(WeightConvention.Known.BODYWEIGHT)).isNull()
    }

    @Test
    fun aMissingExerciseStillCountsItsSets() {
        val block = block(TrackingType.Known.REPS_WEIGHT, *three(8, 60.0)).copy(exercise = null)

        assertThat(BlockSummary.of(block, danish)).isEqualTo(BlockSummary(sets = 3, differ = false, warmups = 0))
    }
}
