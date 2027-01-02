package dk.rohden.denz.domain.records

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isCloseTo
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import dk.rohden.denz.domain.exercise.PbThreshold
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

    private fun shown(records: CurrentRecords) = records.all.map { it.type to it.value }

    // "Reps, duration and distance records"

    @Test
    fun theMostRepsIsTheRepsRecord() {
        val type = TrackingType.Known.REPS
        val records =
            trackedRecords(
                type,
                *listOf(20, 30, 25)
                    .mapIndexed {
                        day,
                        r,
                        ->
                        trackedSet(day, type, reps = r)
                    }.toTypedArray(),
            )

        assertThat(shown(records)).containsExactly(RecordType.MOST_REPS to RecordValue(reps = 30))
        assertThat(records.main?.type).isEqualTo(RecordType.MOST_REPS)
    }

    @Test
    fun theLongestDurationIsTheDurationRecord() {
        val type = TrackingType.Known.DURATION
        val holds = listOf(90.0, 130.0, 105.0).mapIndexed { day, s -> trackedSet(day, type, seconds = s) }

        val records = trackedRecords(type, *holds.toTypedArray())

        assertThat(shown(records))
            .containsExactly(RecordType.LONGEST_DURATION to RecordValue(durationSeconds = 130.0))
        assertThat(records.main?.type).isEqualTo(RecordType.LONGEST_DURATION)
    }

    @Test
    fun theLongestDistanceIsTheDistanceRecord() {
        val type = TrackingType.Known.DISTANCE

        val records = trackedRecords(type, trackedSet(0, type, metres = 3_000.0), trackedSet(1, type, metres = 4_200.0))

        assertThat(shown(records)).containsExactly(RecordType.LONGEST_DISTANCE to RecordValue(distanceM = 4_200.0))
        assertThat(records.main?.type).isEqualTo(RecordType.LONGEST_DISTANCE)
    }

    // "Distance and duration records with minimum distance for pace"

    private fun run(
        day: Int,
        metres: Double?,
        seconds: Double?,
    ) = trackedSet(day, TrackingType.Known.DISTANCE_DURATION, seconds = seconds, metres = metres)

    private fun runs(
        vararg sets: RecordSet,
        minDistanceM: Double? = null,
    ) = trackedRecords(TrackingType.Known.DISTANCE_DURATION, *sets, minDistanceM = minDistanceM)

    @Test
    fun aShortSprintDoesNotSetThePaceRecord() {
        val records = runs(run(0, 1_000.0, 240.0), run(1, 5_000.0, 1_500.0), minDistanceM = 5_000.0)

        val pace = checkNotNull(records[RecordType.FASTEST_PACE]?.value)
        assertThat(pace).isEqualTo(RecordValue(durationSeconds = 1_500.0, distanceM = 5_000.0))
        assertThat(Pace.secondsPerMetre(1_500.0, 5_000.0)).isCloseTo(0.3, 1e-9)
        assertThat(records[RecordType.LONGEST_DISTANCE]?.value).isEqualTo(RecordValue(distanceM = 5_000.0))
        assertThat(records.main?.type).isEqualTo(RecordType.LONGEST_DISTANCE)
    }

    @Test
    fun withoutAQualifyingRunThereIsNoPaceRecord() {
        val records = runs(run(0, 3_000.0, 900.0), run(1, 3_000.0, 800.0), minDistanceM = 5_000.0)

        assertThat(shown(records)).containsExactly(RecordType.LONGEST_DISTANCE to RecordValue(distanceM = 3_000.0))
    }

    @Test
    fun withoutAMinimumDistanceEveryRunCountsForPace() {
        val records = runs(run(0, 5_000.0, 1_500.0), run(1, 1_000.0, 240.0))

        assertThat(records[RecordType.FASTEST_PACE]?.value)
            .isEqualTo(RecordValue(durationSeconds = 240.0, distanceM = 1_000.0))
    }

    @Test
    fun aNearZeroDistanceHasNoPaceButIsTheLongestDistance() {
        val records = runs(run(0, 0.05, 600.0))

        assertThat(shown(records)).containsExactly(RecordType.LONGEST_DISTANCE to RecordValue(distanceM = 0.05))
    }

    @Test
    fun tenMetresIsTheShortestDistanceWithAPace() {
        val records = runs(run(0, 9.9, 1.0), run(1, 10.0, 2.0))

        assertThat(records[RecordType.FASTEST_PACE]?.value)
            .isEqualTo(RecordValue(durationSeconds = 2.0, distanceM = 10.0))
    }

    @Test
    fun aMinimumDistanceBelowTenMetresDoesNotLowerTheLimit() {
        val records = runs(run(0, 8.0, 2.0), minDistanceM = 5.0)

        assertThat(shown(records)).containsExactly(RecordType.LONGEST_DISTANCE to RecordValue(distanceM = 8.0))
    }

    @Test
    fun theSamePaceOverAnotherDistanceIsNoNewRecord() {
        val type = TrackingType.Known.DISTANCE_DURATION
        val setup = RecordSetup(type, WeightConvention.Known.TOTAL_INCL_BAR, PbThreshold.MinDistance(null))

        val timeline = timeline(run(0, 5_000.0, 1_500.0), run(1, 1_000.0, 300.0), setup = setup)

        assertThat(timeline.eventsOf("workout-1")).isEmpty()
    }

    @Test
    fun aRunWithoutADurationOrADistanceDoesNotCount() {
        val records = runs(run(0, 5_000.0, null), run(1, null, 1_500.0))

        assertThat(records.all).isEmpty()
    }

    // "Weight and distance record with minimum distance"

    private fun carry(
        day: Int,
        kilograms: Double,
        metres: Double,
        convention: WeightConvention = WeightConvention.Known.PER_HAND,
    ) = trackedSet(
        day,
        TrackingType.Known.WEIGHT_DISTANCE,
        weightKg = kilograms,
        metres = metres,
        convention = convention,
    )

    private fun carries(
        vararg sets: RecordSet,
        minDistanceM: Double? = null,
        convention: WeightConvention = WeightConvention.Known.PER_HAND,
    ) = trackedRecords(TrackingType.Known.WEIGHT_DISTANCE, *sets, minDistanceM = minDistanceM, convention = convention)

    @Test
    fun aCarryBelowTheMinimumDistanceDoesNotCount() {
        val records = carries(carry(0, 40.0, 10.0), carry(1, 32.0, 30.0), minDistanceM = 20.0)

        assertThat(shown(records))
            .containsExactly(RecordType.HEAVIEST_AT_DISTANCE to RecordValue(weightKg = 32.0, distanceM = 30.0))
        assertThat(records.main?.type).isEqualTo(RecordType.HEAVIEST_AT_DISTANCE)
    }

    @Test
    fun withoutAMinimumDistanceEveryCarryCounts() {
        val records = carries(carry(0, 40.0, 10.0), carry(1, 32.0, 30.0))

        assertThat(records.main?.value).isEqualTo(RecordValue(weightKg = 40.0, distanceM = 10.0))
    }

    @Test
    fun anAssistedCarryIsBetterWithLessAssistance() {
        val assisted = WeightConvention.Known.ASSISTED

        val records =
            carries(carry(0, 30.0, 20.0, assisted), carry(1, 20.0, 20.0, assisted), convention = assisted)

        assertThat(records.main?.value?.weightKg).isEqualTo(20.0)
    }

    // "Unreadable data never breaks records"

    @Test
    fun anUnknownTrackingTypeOrConventionHasNoRecords() {
        val unknownType = TrackingType.Unknown("later")
        val unknownConvention = WeightConvention.Unknown("later")

        assertThat(trackedRecords(unknownType, trackedSet(0, unknownType, reps = 5, weightKg = 80.0)).all).isEmpty()
        assertThat(
            carries(carry(0, 40.0, 10.0, unknownConvention), convention = unknownConvention).all,
        ).isEmpty()
        TrackingType.Known.entries.forEach {
            assertThat(RecordRules.typesFor(it, unknownConvention)).isEmpty()
        }
    }
}
