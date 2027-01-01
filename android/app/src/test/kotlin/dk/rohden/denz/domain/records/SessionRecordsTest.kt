package dk.rohden.denz.domain.records

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import dk.rohden.denz.domain.exercise.WeightConvention
import org.junit.Test

class SessionRecordsTest {
    private fun listed(
        vararg sets: RecordSet,
        setup: RecordSetup = setup(),
    ) = SessionRecords
        .of("workout-1", listOf(timeline(*sets, setup = setup)))
        .exercises
        .flatMap { it.records }
        .map { Triple(it.type, it.value.weightKg to it.value.reps, it.previous?.reps) }

    @Test
    fun theBestNewValueOfATypeIsListedOnceWithWhatThereWasBeforeTheWorkout() {
        val records =
            SessionRecords.of(
                "workout-1",
                listOf(timeline(recordSet(0, 5, 80.0), recordSet(1, 5, 82.5), recordSet(1, 5, 85.0, position = 1))),
            )

        val heaviest =
            records.exercises
                .single()
                .records
                .single { it.type == RecordType.HEAVIEST }
        assertThat(heaviest.value).isEqualTo(heaviest(85.0, 5))
        assertThat(heaviest.previous).isEqualTo(heaviest(80.0, 5))
    }

    @Test
    fun repsAreListedAtTheHeaviestWeightOnly() {
        val records =
            listed(
                recordSet(0, 10, 60.0),
                recordSet(0, 8, 70.0, position = 1),
                recordSet(0, 5, 80.0, position = 2),
                recordSet(1, 12, 60.0),
                recordSet(1, 9, 70.0, position = 1),
            ).filter { it.first == RecordType.REPS_AT_WEIGHT }

        assertThat(records).containsExactly(Triple(RecordType.REPS_AT_WEIGHT, 70.0 to 9, 8))
    }

    @Test
    fun assistedRepsAreListedAtTheLeastAssistanceOnly() {
        val assisted = setup(convention = WeightConvention.Known.ASSISTED)

        fun set(
            day: Int,
            reps: Int,
            weightKg: Double,
            position: Int = 0,
        ) = recordSet(day, reps, weightKg, position, assisted.convention)

        val records =
            listed(
                set(0, 5, 20.0),
                set(0, 5, 30.0, position = 1),
                set(0, 5, 10.0, position = 2),
                set(1, 8, 20.0),
                set(1, 9, 30.0, position = 1),
                setup = assisted,
            )

        assertThat(records).containsExactly(Triple(RecordType.REPS_AT_WEIGHT, 20.0 to 8, 5))
    }

    @Test
    fun theRepRecordOfTheHeaviestSetIsLeftOut() {
        val types =
            listed(
                recordSet(0, 5, 80.0),
                recordSet(0, 3, 85.0, position = 1),
                recordSet(1, 5, 85.0),
                setup = setup(minReps = 5),
            ).map { it.first }

        assertThat(types).containsExactly(RecordType.HEAVIEST, RecordType.E1RM)
    }

    @Test
    fun theFirstWorkoutOfAnExerciseHasNoNewRecords() {
        val records =
            SessionRecords.of(
                "workout-0",
                listOf(timeline(recordSet(0, 12, 16.0), recordSet(0, 12, 20.0, 1))),
            )

        assertThat(records.exercises).isEmpty()
    }
}
