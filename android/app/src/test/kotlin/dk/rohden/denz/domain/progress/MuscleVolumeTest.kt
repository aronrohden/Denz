package dk.rohden.denz.domain.progress

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isCloseTo
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import dk.rohden.denz.domain.bodymap.Emphasis
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.VolumeRules
import dk.rohden.denz.domain.workout.WORKOUT_START
import dk.rohden.denz.domain.workout.activeWorkout
import dk.rohden.denz.domain.workout.workoutExercise
import dk.rohden.denz.domain.workout.workoutSet
import org.junit.Test
import kotlin.random.Random

private val CHEST = MuscleRef("chest", "Chest", "muscle.chest")
private val TRICEPS = MuscleRef("triceps", "Triceps", "muscle.triceps")
private val FRONT = MuscleRef("front", "Front delts", "muscle.front_delts")
private val ABS = MuscleRef("abs", "Abs", "muscle.abs")

class MuscleVolumeTest {
    private fun set(
        exercise: String,
        values: SetValues,
        type: TrackingType = TrackingType.Known.REPS_WEIGHT,
        convention: WeightConvention = WeightConvention.Known.TOTAL_INCL_BAR,
        kind: SetKind = SetKind.Known.WORKING,
    ) = CompletedSet(exercise, null, type, convention, kind, values)

    private fun workout(vararg sets: CompletedSet) =
        WorkoutAggregate.of("id", WORKOUT_START, "Europe/Copenhagen", sets.toList())

    private fun totals(
        workout: WorkoutAggregate,
        tags: Map<String, List<MuscleRef>>,
        bodyweight: Double? = null,
    ) = MuscleTotals.of(listOf(workout), tags) { bodyweight }

    @Test
    fun aSetCountsFullyForThePrimaryHalfForTheSecondaryAndAQuarterForTheTertiary() {
        val totals =
            totals(
                workout(set("press", SetValues(10, 100.0))),
                mapOf("press" to listOf(CHEST, TRICEPS, FRONT)),
            )

        assertThat(totals.muscles)
            .containsExactly(
                MuscleVolume(CHEST, 1000.0, 1),
                MuscleVolume(TRICEPS, 500.0, 1),
                MuscleVolume(FRONT, 250.0, 1),
            )
        assertThat(totals.needsBodyweight).isFalse()
    }

    @Test
    fun setsWithoutVolumeCountAsSetsOnlyAndAreLow() {
        val plank = set("plank", SetValues(durationSeconds = 60.0), TrackingType.Known.DURATION)
        val totals = totals(workout(plank, plank), mapOf("plank" to listOf(ABS)))

        assertThat(totals.muscles).containsExactly(MuscleVolume(ABS, 0.0, 2))
        assertThat(VolumeLevels.of(totals.muscles)["abs"]).isEqualTo(Emphasis.LIGHT)
    }

    @Test
    fun bodyweightSetsWithoutABodyweightAreSetsOnlyAndAreToldOf() {
        val pullUps =
            workout(set("pull", SetValues(8), convention = WeightConvention.Known.BODYWEIGHT))
        val tags = mapOf("pull" to listOf(MuscleRef("lats", "Lats", "muscle.lats")))

        val unknown = totals(pullUps, tags)
        val known = totals(pullUps, tags, bodyweight = 80.0)

        assertThat(unknown.muscles.single().volumeKg).isEqualTo(0.0)
        assertThat(unknown.muscles.single().sets).isEqualTo(1)
        assertThat(unknown.needsBodyweight).isTrue()
        assertThat(known.muscles.single().volumeKg).isEqualTo(640.0)
        assertThat(known.needsBodyweight).isFalse()
    }

    @Test
    fun assistanceBeyondTheBodyweightTakesNoVolumeAway() {
        val assisted = set("pull", SetValues(8, 100.0), convention = WeightConvention.Known.ASSISTED)

        assertThat(workout(assisted).volume(80.0).kilograms).isEqualTo(0.0)
    }

    @Test
    fun muscleGroupsAreOrderedByVolumeThenSetsThenName() {
        val totals =
            totals(
                workout(
                    set("a", SetValues(10, 10.0)),
                    set("b", SetValues(durationSeconds = 5.0), TrackingType.Known.DURATION),
                    set("c", SetValues(durationSeconds = 5.0), TrackingType.Known.DURATION),
                    set("c", SetValues(durationSeconds = 5.0), TrackingType.Known.DURATION),
                    set("d", SetValues(durationSeconds = 5.0), TrackingType.Known.DURATION),
                ),
                mapOf("a" to listOf(TRICEPS), "b" to listOf(CHEST), "c" to listOf(FRONT), "d" to listOf(ABS)),
            )

        assertThat(totals.muscles.map { it.muscle }).containsExactly(TRICEPS, FRONT, ABS, CHEST)
    }

    @Test
    fun aGroupOfTwoExercisesIsSummedAndWarmUpsCount() {
        val totals =
            totals(
                workout(
                    set("press", SetValues(10, 100.0), kind = SetKind.Known.WARMUP),
                    set("fly", SetValues(10, 20.0)),
                ),
                mapOf("press" to listOf(CHEST), "fly" to listOf(CHEST)),
            )

        assertThat(totals.muscles).containsExactly(MuscleVolume(CHEST, 1200.0, 2))
    }

    @Test
    fun levelsAreThirdsOfTheMostTrainedGroup() {
        fun volume(
            id: String,
            kilograms: Double,
        ) = MuscleVolume(MuscleRef(id, id, null), kilograms, 1)

        val levels =
            VolumeLevels.of(
                listOf(
                    volume("max", 4200.0),
                    volume("above", 2801.0),
                    volume("twoThirds", 2800.0),
                    volume("third", 1400.0),
                    volume("quarter", 1050.0),
                ),
            )

        assertThat(levels).isEqualTo(
            mapOf(
                "max" to Emphasis.STRONG,
                "above" to Emphasis.STRONG,
                "twoThirds" to Emphasis.MEDIUM,
                "third" to Emphasis.LIGHT,
                "quarter" to Emphasis.LIGHT,
            ),
        )
    }

    @Test
    fun theAggregateVolumeEqualsTheVolumeRuleForRandomWorkouts() {
        val random = Random(20270102)
        val types = TrackingType.Known.entries + TrackingType.Unknown("new")
        val conventions = WeightConvention.Known.entries + WeightConvention.Unknown("new")
        repeat(500) { history ->
            val exercises =
                List(random.nextInt(1, 5)) { index ->
                    val sets =
                        List(random.nextInt(1, 6)) { number ->
                            val values =
                                SetValues(
                                    reps = listOf(null, -1, random.nextInt(0, 30)).random(random),
                                    weightKg = listOf(null, -5.0, random.nextDouble(0.0, 200.0)).random(random),
                                )
                            workoutSet("$index-$number", number, SetStatus.Known.COMPLETED, values = values)
                        }
                    workoutExercise("$index", index, *sets.toTypedArray()).copy(
                        exerciseId = "exercise-${random.nextInt(3)}",
                        trackingType =
                            if (random.nextBoolean()) TrackingType.Known.REPS_WEIGHT else types.random(random),
                        convention = conventions.random(random),
                    )
                }
            val workout = activeWorkout(*exercises.toTypedArray())
            val bodyweight = listOf(null, random.nextDouble(40.0, 150.0)).random(random)
            val aggregate =
                workout(
                    *exercises
                        .flatMap { entry ->
                            entry.sets.map {
                                CompletedSet(
                                    entry.exerciseId,
                                    entry.optionId,
                                    entry.trackingType,
                                    entry.convention,
                                    it.kind,
                                    it.values,
                                )
                            }
                        }.toTypedArray(),
                )

            val expected = VolumeRules.volume(workout) { bodyweight }
            val actual = aggregate.volume(bodyweight)

            assertThat(actual.kilograms, "history $history").isCloseTo(expected.kilograms, 1e-6)
            assertThat(actual.bodyweightReps, "history $history").isEqualTo(expected.bodyweightReps)
        }
    }
}
