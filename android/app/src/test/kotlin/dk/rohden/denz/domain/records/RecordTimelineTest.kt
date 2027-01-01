package dk.rohden.denz.domain.records

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEmpty
import assertk.assertions.isNull
import dk.rohden.denz.domain.exercise.PbThreshold
import dk.rohden.denz.domain.exercise.WeightConvention
import org.junit.Test
import kotlin.random.Random

private const val HISTORIES = 200

class RecordTimelineTest {
    private fun RecordTimeline.newRecords(day: Int) = eventsOf("workout-$day").filter { it.previous != null }

    @Test
    fun noHistoryGivesNoRecord() {
        val records = timeline().current()

        assertThat(records.all).isEmpty()
        assertThat(records.main).isNull()
    }

    @Test
    fun aTieIsNotANewRecord() {
        val timeline = timeline(recordSet(0, 5, 80.0), recordSet(1, 5, 80.0))

        assertThat(timeline.eventsOf("workout-1")).isEmpty()
    }

    @Test
    fun theFirstTimeSetsABaseline() {
        val timeline = timeline(recordSet(0, 12, 16.0))

        assertThat(timeline.current().main?.value).isEqualTo(heaviest(16.0, 12))
        assertThat(timeline.newRecords(0)).isEmpty()
    }

    @Test
    fun theWholeFirstWorkoutIsTheBaseline() {
        val timeline = timeline(recordSet(0, 12, 16.0), recordSet(0, 12, 20.0, position = 1))

        assertThat(timeline.current().main?.value).isEqualTo(heaviest(20.0, 12))
        assertThat(timeline.newRecords(0)).isEmpty()
    }

    @Test
    fun twoSetsOfOneWorkoutAreBothNewAndKeepTheBestBeforeIt() {
        val timeline = timeline(recordSet(0, 5, 80.0), recordSet(1, 5, 82.5), recordSet(1, 5, 85.0, position = 1))

        val new = timeline.newRecords(1).filter { it.type == RecordType.HEAVIEST }
        assertThat(new.map { it.source.setId }).containsExactly("1-0", "1-1")
        assertThat(new.map { it.previous }).containsExactly(heaviest(80.0, 5), heaviest(80.0, 5))
    }

    @Test
    fun setsAreOrderedByWorkoutStartThenCompletionThenPosition() {
        val first = recordSet(1, 5, 80.0, position = 1).let { it.copy(completedAt = it.startedAt) }
        val second = recordSet(1, 5, 82.5, position = 0).let { it.copy(completedAt = it.startedAt.plusSeconds(60)) }
        val uncompleted = recordSet(1, 5, 85.0, position = 2).copy(completedAt = null)

        val timeline = timeline(uncompleted, second, first, recordSet(0, 5, 70.0))

        assertThat(timeline.newRecords(1).filter { it.type == RecordType.HEAVIEST }.map { it.source.setId })
            .containsExactly("1-1", "1-0", "1-2")
    }

    @Test
    fun asOfAWorkoutHoldsWhatCameBeforeIt() {
        val before = recordSet(0, 5, 80.0)
        val workout = recordSet(1, 5, 85.0)
        val timeline = timeline(before, workout, recordSet(2, 5, 90.0))

        val records = timeline.asOf(workout.startedAt, workout.workoutId)

        assertThat(records.main?.value).isEqualTo(heaviest(80.0, 5))
        assertThat(records.including(listOf(workout)).main?.value).isEqualTo(heaviest(85.0, 5))
        assertThat(timeline.current().main?.value).isEqualTo(heaviest(90.0, 5))
    }

    @Test
    fun setsOfAnotherSetupAreLeftOut() {
        val perHand = WeightConvention.Known.PER_HAND

        val timeline =
            timeline(
                recordSet(0, 5, 40.0, convention = perHand),
                recordSet(1, 5, 30.0, convention = WeightConvention.Known.SINGLE),
                setup = setup(convention = WeightConvention.Known.SINGLE),
            )

        assertThat(timeline.current().main?.value).isEqualTo(heaviest(30.0, 5))
        assertThat(
            timeline
                .current()
                .including(listOf(recordSet(2, 5, 50.0, convention = perHand)))
                .main
                ?.value,
        ).isEqualTo(heaviest(30.0, 5))
    }

    /** Few weights and reps, so that ties and repeats happen often. */
    private fun history(random: Random): List<RecordSet> =
        (0 until random.nextInt(1, 10)).flatMap { day ->
            List(random.nextInt(1, 6)) { position ->
                recordSet(day, random.nextInt(1, 16), 60.0 + 2.5 * random.nextInt(0, 6), position)
            }
        }

    private fun forHistories(check: (List<RecordSet>, RecordSetup, Random) -> Unit) =
        repeat(HISTORIES) { seed ->
            val random = Random(seed)
            val sets = history(random)
            try {
                check(sets, setup(minReps = random.nextInt(1, 9)), random)
            } catch (failure: AssertionError) {
                throw AssertionError("Seed $seed: ${failure.message}", failure)
            }
        }

    private fun CurrentRecords.values() = all.map { Triple(it.type, it.value, it.source.setId) }

    @Test
    fun foldingAllSetsEqualsFoldingAPrefixAndThenTheRest() =
        forHistories { sets, setup, random ->
            val cut = random.nextInt(sets.size + 1)

            val whole = RecordTimeline.fold(PRESS, sets, setup).current()
            val inTwo = RecordTimeline.fold(PRESS, sets.take(cut), setup).current().including(sets.drop(cut))

            assertThat(inTwo.values()).isEqualTo(whole.values())
        }

    @Test
    fun theCurrentRecordsAreTheBestQualifyingSets() =
        forHistories { sets, setup, _ ->
            val records = RecordTimeline.fold(PRESS, sets, setup).current()
            val minReps = (setup.threshold as PbThreshold.MinReps).reps
            val qualifying = sets.filter { checkNotNull(it.reps) >= minReps }

            assertThat(records[RecordType.HEAVIEST]?.value?.weightKg)
                .isEqualTo(qualifying.maxOfOrNull { checkNotNull(it.weightKg) })
            assertThat(records[RecordType.E1RM]?.value?.estimatedKg)
                .isEqualTo(
                    qualifying
                        .filter { checkNotNull(it.reps) <= 12 }
                        .maxOfOrNull { Epley.oneRepMax(checkNotNull(it.weightKg), checkNotNull(it.reps)) },
                )
            sets.groupBy { checkNotNull(it.weightKg) }.forEach { (weight, atWeight) ->
                assertThat(records.repsAt(weight)?.value?.reps).isEqualTo(atWeight.maxOf { checkNotNull(it.reps) })
            }
        }

    @Test
    fun noTieIsARecordAndNoFirstWorkoutHasANewOne() =
        forHistories { sets, setup, _ ->
            val timeline = RecordTimeline.fold(PRESS, sets, setup)
            val events = sets.map { it.workoutId }.distinct().flatMap(timeline::eventsOf)

            assertThat(events).isNotEmpty()
            events
                .groupBy { it.type to it.value.weightKg.takeIf { _ -> it.type == RecordType.REPS_AT_WEIGHT } }
                .values
                .forEach { ofOneRecord ->
                    ofOneRecord.zipWithNext { earlier, later ->
                        assertThat(
                            RecordRules.isBetter(later.type, later.value, earlier.value, setup.convention),
                        ).isEqualTo(true)
                    }
                    val baseline = ofOneRecord.first().source.workoutId
                    assertThat(ofOneRecord.filter { it.source.workoutId == baseline && it.previous != null }).isEmpty()
                }
        }
}
