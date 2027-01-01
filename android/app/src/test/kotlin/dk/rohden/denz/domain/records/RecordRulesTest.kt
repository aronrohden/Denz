package dk.rohden.denz.domain.records

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isCloseTo
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.workout.WorkoutExercise
import org.junit.Test

private val NONE = WeightConvention.fromCode(WorkoutExercise.NO_CODE)

class RecordRulesTest {
    private fun types(convention: WeightConvention) = RecordRules.typesFor(TrackingType.Known.REPS_WEIGHT, convention)

    @Test
    fun eachConventionHasItsRecordTypes() {
        val loaded = arrayOf(RecordType.HEAVIEST, RecordType.E1RM, RecordType.REPS_AT_WEIGHT)
        listOf(
            WeightConvention.Known.TOTAL_INCL_BAR,
            WeightConvention.Known.PER_HAND,
            WeightConvention.Known.SINGLE,
            WeightConvention.Known.STACK,
        ).forEach { assertThat(types(it)).containsExactly(*loaded) }
        assertThat(types(NONE)).containsExactly(*loaded)
        assertThat(types(WeightConvention.Known.WEIGHTED))
            .containsExactly(RecordType.HEAVIEST, RecordType.REPS_AT_WEIGHT)
        assertThat(types(WeightConvention.Known.ASSISTED))
            .containsExactly(RecordType.LEAST_ASSISTANCE, RecordType.REPS_AT_WEIGHT)
        assertThat(types(WeightConvention.Known.BODYWEIGHT)).containsExactly(RecordType.MOST_REPS)
        assertThat(types(WeightConvention.Unknown("later"))).isEmpty()
        assertThat(
            RecordRules.typesFor(TrackingType.Unknown("later"), WeightConvention.Known.STACK),
        ).isEmpty()
    }

    @Test
    fun aSetWithoutWhatItsTypeNeedsHoldsNoRecord() {
        assertThat(RecordRules.qualifying(recordSet(0, 5, null), setup().threshold)).isEmpty()
        assertThat(RecordRules.qualifying(recordSet(0, 5, 80.0).copy(reps = null), setup().threshold)).isEmpty()
    }

    // "Heaviest weight at the qualifying reps"

    @Test
    fun minimumRepsIsRespected() {
        val records = timeline(recordSet(0, 3, 90.0), recordSet(1, 5, 80.0), setup = setup(minReps = 5)).current()

        assertThat(records[RecordType.HEAVIEST]?.value).isEqualTo(heaviest(80.0, 5))
    }

    @Test
    fun anySetCountsAtMinimumOne() {
        val records = timeline(recordSet(0, 3, 90.0), recordSet(1, 5, 80.0)).current()

        assertThat(records[RecordType.HEAVIEST]?.value).isEqualTo(heaviest(90.0, 3))
    }

    @Test
    fun moreRepsAtTheSameTopWeightIsOnlyARepRecord() {
        val timeline = timeline(recordSet(0, 5, 80.0), recordSet(1, 7, 80.0), setup = setup(minReps = 5))

        assertThat(timeline.current()[RecordType.HEAVIEST]?.value).isEqualTo(heaviest(80.0, 5))
        val new = timeline.eventsOf("workout-1").filter { it.previous != null }
        assertThat(new.map { it.type }).containsExactly(RecordType.E1RM, RecordType.REPS_AT_WEIGHT)
        assertThat(new.last().value).isEqualTo(heaviest(80.0, 7))
    }

    // "Estimated one-rep max"

    @Test
    fun theEpleyEstimateIsTheHighestOfAllSets() {
        val best = timeline(recordSet(0, 5, 80.0), recordSet(0, 3, 85.0, position = 1)).current()[RecordType.E1RM]

        assertThat(checkNotNull(best?.value?.estimatedKg)).isCloseTo(93.5, 1e-9)
        assertThat(best?.value?.weightKg).isEqualTo(85.0)
        assertThat(best?.value?.reps).isEqualTo(3)
    }

    @Test
    fun oneRepEstimatesItsOwnWeight() {
        assertThat(Epley.oneRepMax(100.0, 1)).isEqualTo(100.0)
    }

    @Test
    fun highRepSetsAreNotEstimated() {
        val records = timeline(recordSet(0, 15, 12.0), recordSet(1, 15, 14.0)).current()

        assertThat(records[RecordType.E1RM]).isNull()
        assertThat(timeline(recordSet(0, 12, 12.0)).current()[RecordType.E1RM]).isNotNull()
    }

    @Test
    fun thereIsNoEstimateForAssisted() {
        val assisted = WeightConvention.Known.ASSISTED
        val records =
            timeline(recordSet(0, 8, 20.0, convention = assisted), setup = setup(convention = assisted)).current()

        assertThat(records[RecordType.E1RM]).isNull()
        assertThat(records.main?.type).isEqualTo(RecordType.LEAST_ASSISTANCE)
    }

    // "Most reps at a weight"

    @Test
    fun moreRepsAtAKnownWeightIsANewRecord() {
        val timeline = timeline(recordSet(0, 8, 60.0), recordSet(1, 10, 60.0))

        val new = timeline.eventsOf("workout-1").single { it.type == RecordType.REPS_AT_WEIGHT }
        assertThat(new.value).isEqualTo(heaviest(60.0, 10))
        assertThat(new.previous).isEqualTo(heaviest(60.0, 8))
    }

    @Test
    fun aNewWeightIsNoRepRecordButCanBeTheHeaviest() {
        val timeline = timeline(recordSet(0, 8, 60.0), recordSet(1, 8, 62.5))

        val new = timeline.eventsOf("workout-1").filter { it.previous != null }
        assertThat(new.map { it.type }).containsExactly(RecordType.HEAVIEST, RecordType.E1RM)
    }

    @Test
    fun aNewWeightDoneTwiceInOneWorkoutIsItsBaseline() {
        val timeline = timeline(recordSet(0, 8, 70.0), recordSet(1, 8, 62.5), recordSet(1, 10, 62.5, position = 1))

        assertThat(
            timeline.eventsOf("workout-1").filter { it.type == RecordType.REPS_AT_WEIGHT && it.previous != null },
        ).isEmpty()
        assertThat(
            timeline
                .current()
                .repsAt(62.5)
                ?.value
                ?.reps,
        ).isEqualTo(10)
    }

    @Test
    fun repRecordsIgnoreTheMinimumReps() {
        val records = timeline(recordSet(0, 3, 90.0), setup = setup(minReps = 5)).current()

        assertThat(records.repsAt(90.0)?.value?.reps).isEqualTo(3)
        assertThat(records.main).isNull()
    }

    @Test
    fun aWeightEnteredInPoundsIsOneBucketAndNoNewHeaviest() {
        val kilograms = WeightUnit.LB.toCanonical(135.0)
        val timeline = timeline(recordSet(0, 8, kilograms), recordSet(1, 10, kilograms + 1e-9))

        val new = timeline.eventsOf("workout-1").filter { it.previous != null }
        assertThat(new.map { it.type }).containsExactly(RecordType.E1RM, RecordType.REPS_AT_WEIGHT)
        assertThat(timeline.current().all.count { it.type == RecordType.REPS_AT_WEIGHT }).isEqualTo(1)
    }

    // "Weight-entry conventions decide record direction"

    private fun records(
        convention: WeightConvention,
        minReps: Int,
        vararg sets: Pair<Int, Double?>,
    ) = timeline(
        *sets
            .mapIndexed { day, (reps, weight) -> recordSet(day, reps, weight, convention = convention) }
            .toTypedArray(),
        setup = setup(minReps, convention),
    ).current()

    @Test
    fun theLeastAssistanceIsTheAssistedRecord() {
        val records = records(WeightConvention.Known.ASSISTED, 5, 8 to 30.0, 8 to 20.0)

        assertThat(records.main?.value).isEqualTo(heaviest(20.0, 8))
    }

    @Test
    fun anAssistedSetBelowTheQualifyingRepsDoesNotCount() {
        val records = records(WeightConvention.Known.ASSISTED, 5, 3 to 10.0, 6 to 20.0)

        assertThat(records.main?.value).isEqualTo(heaviest(20.0, 6))
    }

    @Test
    fun aBodyweightOptionHasOnlyMostReps() {
        val records = records(WeightConvention.Known.BODYWEIGHT, 5, 20 to null, 25 to null, 18 to null)

        assertThat(
            records.all.map { it.type to it.value },
        ).containsExactly(RecordType.MOST_REPS to RecordValue(reps = 25))
    }

    @Test
    fun aWeightedOptionComparesTheAddedWeight() {
        val records = records(WeightConvention.Known.WEIGHTED, 5, 5 to 10.0, 5 to 15.0)

        assertThat(records.main?.value).isEqualTo(heaviest(15.0, 5))
        assertThat(records[RecordType.E1RM]).isNull()
    }

    // "Exercises without equipment have records"

    @Test
    fun anExerciseWithoutEquipmentIsReadLikeATotalWeight() {
        val records = records(NONE, 5, 3 to 30.0, 5 to 25.0)

        assertThat(records.main?.value).isEqualTo(heaviest(25.0, 5))
        assertThat(records[RecordType.E1RM]).isNotNull()
    }
}
