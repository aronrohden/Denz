package dk.rohden.denz.domain.workout

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.gym.WeightProfile
import dk.rohden.denz.domain.gym.WeightRange
import dk.rohden.denz.domain.program.SetKind
import org.junit.Test

class IncreaseSuggestionTest {
    private val rack = WeightProfile.Range(WeightRange(20.0, 100.0, 2.5))

    private fun done(
        kilograms: Double,
        reps: Int = 8,
        target: Int? = 8,
        status: SetStatus = SetStatus.Known.COMPLETED,
    ) = PerformedSet("last", status, SetValues(reps, kilograms), SetValues(reps = target))

    private fun suggestion(
        vararg lastWorkout: PerformedSet,
        profile: WeightProfile? = rack,
        convention: WeightConvention.Known = WeightConvention.Known.TOTAL_INCL_BAR,
        trackingType: TrackingType.Known = TrackingType.Known.REPS_WEIGHT,
    ) = IncreaseSuggestion.of(trackingType, convention, lastWorkout.toList(), profile)

    @Test
    fun aWorkoutCompletedInFullSuggestsTheGymsNextWeight() {
        assertThat(suggestion(done(60.0), done(60.0), done(60.0))).isEqualTo(Suggestion(62.5, fromKg = 60.0))
    }

    @Test
    fun theStepIsFromTheHeaviestSetAndRisingWeightsAreFine() {
        assertThat(suggestion(done(60.0), done(62.5), done(65.0))).isEqualTo(Suggestion(67.5, fromKg = 65.0))
    }

    @Test
    fun aSkippedSetStopsIt() {
        assertThat(suggestion(done(60.0), done(60.0), done(60.0, status = SetStatus.Known.SKIPPED))).isNull()
    }

    @Test
    fun aLighterLaterSetStopsIt() {
        assertThat(suggestion(done(60.0), done(60.0), done(55.0))).isNull()
    }

    @Test
    fun aMissedTargetStopsItAndASetWithoutOneNeedsNone() {
        assertThat(suggestion(done(60.0), done(60.0), done(60.0, reps = 6))).isNull()
        assertThat(suggestion(done(60.0, reps = 6, target = null))).isEqualTo(Suggestion(62.5, fromKg = 60.0))
    }

    @Test
    fun anAssistedExerciseStepsTheAssistanceDown() {
        val machine = WeightProfile.Increment(5.0)
        val assisted = WeightConvention.Known.ASSISTED

        assertThat(suggestion(done(30.0), done(30.0), done(30.0), profile = machine, convention = assisted))
            .isEqualTo(Suggestion(25.0, fromKg = 30.0))
        // More assistance on a later set is an easier set.
        assertThat(suggestion(done(30.0), done(35.0), profile = machine, convention = assisted)).isNull()
        assertThat(suggestion(done(35.0), done(30.0), profile = machine, convention = assisted))
            .isEqualTo(Suggestion(25.0, fromKg = 30.0))
    }

    @Test
    fun withoutGymDetailTheDefaultIncrementIsTheStep() {
        val dumbbells = WeightProfile.Increment(2.0)

        assertThat(suggestion(done(20.0), profile = dumbbells, convention = WeightConvention.Known.PER_HAND))
            .isEqualTo(Suggestion(22.0, fromKg = 20.0))
    }

    @Test
    fun thereIsNoneAboveTheHeaviestWeightOrWithoutWeights() {
        assertThat(suggestion(done(100.0))).isNull()
        assertThat(suggestion(done(60.0), profile = WeightProfile.Free)).isNull()
        assertThat(suggestion(done(60.0), profile = null)).isNull()
    }

    @Test
    fun onlyRepsAndAnEnteredWeightAreSuggestedFor() {
        assertThat(suggestion(done(60.0), convention = WeightConvention.Known.BODYWEIGHT)).isNull()
        assertThat(suggestion(done(60.0), trackingType = TrackingType.Known.WEIGHT_DISTANCE)).isNull()
        assertThat(suggestion()).isNull()
    }

    @Test
    fun valuesOutOfRangeStopIt() {
        assertThat(suggestion(done(60.0, reps = 5_000))).isNull()
    }

    @Test
    fun applyingItWritesTheWeightIntoEveryPendingWorkingSetOnly() {
        val entry =
            workoutExercise(
                "press",
                0,
                workoutSet("warm-up", 0, kind = SetKind.Known.WARMUP),
                workoutSet("done", 1, SetStatus.Known.COMPLETED, values = SetValues(8, 60.0)),
                workoutSet("two", 2),
                workoutSet("three", 3, values = SetValues(reps = 6)),
            )

        val edit = IncreaseSuggestion.apply(entry, Suggestion(62.5, fromKg = 60.0))

        assertThat(edit)
            .isEqualTo(
                ApplySuggestion(
                    mapOf("two" to SetValues(weightKg = 62.5), "three" to SetValues(reps = 6, weightKg = 62.5)),
                ),
            )
        val done = workoutExercise("done", 1, workoutSet("a", 0, SetStatus.Known.COMPLETED))
        assertThat(IncreaseSuggestion.apply(done, Suggestion(62.5, fromKg = 60.0))).isNull()
    }
}
