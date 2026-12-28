package dk.rohden.denz.domain.portable

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.hasSize
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.testing.passesImportChecks
import org.junit.Test

/** What Share does with stored values that the app would not let in. */
class ExerciseExportTest {
    private val chest = StoredMuscleGroup("g1", "Chest", 172_800.0, null)
    private val barbell = StoredEquipment("e1", "Barbell", "total_incl_bar", 2.5, true, null)
    private val incline = StoredVariation("v1", "Incline", null)
    private val option = StoredOption("o1", barbell, "total_incl_bar", null, null, null)
    private val exercise =
        StoredExercise(
            movement = "Chest Press",
            variations = listOf(incline),
            alsoKnownAs = null,
            icon = null,
            trackingType = "reps_weight",
            muscles = listOf(chest),
            cooldownSeconds = 90.0,
            defaultKey = null,
            options = listOf(option),
        )

    // Every adjusted file has to pass the checks of an import.
    private fun exported(stored: StoredExercise): PortableFileV3 =
        exerciseShareFile(stored).also { assertThat(passesImportChecks(it)).isTrue() }

    private fun PortableFileV3.exercise() = exercises.single()

    @Test
    fun refusedCharactersAreRemovedFromNames() {
        val file =
            exported(
                exercise.copy(
                    movement = " \u202EChest\u0007 Press\uD800 ",
                    muscles = listOf(chest.copy(name = "Che\u2066st\n")),
                    variations = listOf(incline.copy(name = "\u202A Incline")),
                    options = listOf(option.copy(equipment = barbell.copy(name = "Bar\u2028bell"))),
                ),
            )

        assertThat(file.exercise().movement).isEqualTo("Chest Press")
        assertThat(file.muscleGroups.single().name).isEqualTo("Chest")
        assertThat(file.variations.single().name).isEqualTo("Incline")
        assertThat(file.equipment.single().name).isEqualTo("Barbell")
    }

    @Test
    fun namesOverTheirLimitAreCutWithoutAMark() {
        val file =
            exported(
                exercise.copy(
                    movement = "a".repeat(59) + " " + "b".repeat(10),
                    muscles = listOf(chest.copy(name = "m".repeat(41))),
                ),
            )

        assertThat(file.exercise().movement).isEqualTo("a".repeat(59))
        assertThat(file.muscleGroups.single().name).isEqualTo("m".repeat(40))
        assertThat(exported(exercise.copy(movement = "c".repeat(70))).exercise().movement).isEqualTo("c".repeat(60))
    }

    @Test
    fun onlyTheFirstAlternateNamesThatFitAreKept() {
        fun names(stored: String?) = exported(exercise.copy(alsoKnownAs = stored)).exercise().alsoKnownAs

        assertThat(names("A, B, C, D, E, F, G")).isEqualTo("A, B, C, D, E")
        assertThat(names("A, , \u0007, a, B")).isEqualTo("A, B")
        val long = listOf("a", "b", "c", "d").map { it.repeat(60) }
        assertThat(names(long.joinToString(", "))).isEqualTo(long.take(3).joinToString(", "))
        assertThat(names("x".repeat(70))).isEqualTo("x".repeat(60))
        assertThat(names(", \u0007")).isNull()
    }

    @Test
    fun itemsWithoutAUsableNameAreLeftOutWithWhatUsesThem() {
        val file =
            exported(
                exercise.copy(
                    muscles = listOf(chest.copy(id = "g0", name = "\u0007"), chest),
                    variations = listOf(incline.copy(name = "  ")),
                    options = listOf(option.copy(equipment = barbell.copy(name = "\u202E"))),
                ),
            )

        assertThat(file.muscleGroups.map { it.name }).containsExactly("Chest")
        assertThat(file.exercise().muscles).containsExactly("m1")
        assertThat(file.variations).isEmpty()
        assertThat(file.exercise().variations).isEmpty()
        assertThat(file.equipment).isEmpty()
        assertThat(file.exercise().options).isEmpty()
    }

    @Test
    fun recoveryPeriodsAreRoundedToHoursWithinTheirRange() {
        fun recovery(seconds: Double) =
            exported(exercise.copy(muscles = listOf(chest.copy(recoverySeconds = seconds))))
                .muscleGroups
                .single()
                .recoverySeconds

        assertThat(recovery(5_400.0)).isEqualTo(7_200)
        assertThat(recovery(-10_000.0)).isEqualTo(0)
        assertThat(recovery(9_999_999.0)).isEqualTo(604_800)
    }

    @Test
    fun anIncrementThatCannotBeEnteredIsLeftOut() {
        for (increment in listOf(0.0, -1.0, 50.5)) {
            val equipment = barbell.copy(defaultIncrementKg = increment)
            val file = exported(exercise.copy(options = listOf(option.copy(equipment = equipment))))

            assertThat(file.equipment.single().defaultIncrementKg, name = "$increment").isNull()
        }
    }

    @Test
    fun anUnknownDefaultConventionBecomesThatOfTheFirstOption() {
        val equipment = barbell.copy(defaultConvention = "per_finger")
        val options =
            listOf(option.copy(equipment = equipment, convention = "single"), option.copy(equipment = equipment))

        val file = exported(exercise.copy(options = options))

        assertThat(file.equipment.single().defaultConvention).isEqualTo("single")
    }

    @Test
    fun anUnknownIconIsLeftOut() {
        assertThat(exported(exercise.copy(icon = "unicycle")).exercise().icon).isNull()
    }

    @Test
    fun cooldownsAreRoundedToTheStepWithinTheirRange() {
        fun cooldown(seconds: Double) = exported(exercise.copy(cooldownSeconds = seconds)).exercise().cooldownSeconds

        assertThat(cooldown(92.0)).isEqualTo(90)
        assertThat(cooldown(93.0)).isEqualTo(95)
        assertThat(cooldown(-20.0)).isEqualTo(0)
        assertThat(cooldown(1_000.0)).isEqualTo(600)
    }

    @Test
    fun thresholdsOutOfRangeAreLeftOut() {
        val stored = option.copy(pbMinReps = 51, pbMinDistanceM = -1.0)

        val shared = exported(exercise.copy(options = listOf(stored))).exercise().options.single()

        assertThat(shared.pbMinReps).isNull()
        assertThat(shared.pbMinDistanceM).isNull()
    }

    @Test
    fun repeatedAndSurplusOptionsAreLeftOut() {
        val repeated = listOf(option.copy(pbMinReps = 3), option.copy(pbMinReps = 8))
        val many =
            (1..25).map { option.copy(equipment = barbell.copy(id = "e$it", name = "Bar %02d".format(it))) }

        assertThat(exported(exercise.copy(options = repeated)).exercise().options.map { it.pbMinReps })
            .containsExactly(3)
        val file = exported(exercise.copy(options = many))
        assertThat(file.exercise().options).hasSize(20)
        assertThat(file.equipment.map { it.name }).containsExactly(*Array(20) { "Bar %02d".format(it + 1) })
    }

    @Test
    fun aDefaultKeyOfTheWrongFormIsLeftOut() {
        val file =
            exported(
                exercise.copy(
                    defaultKey = "muscle.chest",
                    muscles = listOf(chest.copy(defaultKey = "Chest")),
                    options = listOf(option.copy(defaultKey = "option.chest_press")),
                ),
            )

        assertThat(file.exercise().defaultKey).isNull()
        assertThat(file.muscleGroups.single().defaultKey).isNull()
        assertThat(
            file
                .exercise()
                .options
                .single()
                .defaultKey,
        ).isNull()
    }

    @Test
    fun aMovementWithoutAUsableCharacterCannotBeShared() {
        assertThat(PortableValidator.validate(exerciseShareFile(exercise.copy(movement = "\u0007 "))))
            .isEqualTo(InvalidCategory.TEXT)
    }

    @Test
    fun sectionsAreOrderedByNameWhileTheExerciseKeepsItsOwnOrder() {
        val triceps = StoredMuscleGroup("g2", "Triceps", 172_800.0, "muscle.triceps")
        val twin = chest.copy(id = "g3", defaultKey = "muscle.chest")

        val file = exported(exercise.copy(muscles = listOf(triceps, chest, twin)))

        assertThat(file.muscleGroups.map { it.name to it.defaultKey })
            .containsExactly("Chest" to null, "Chest" to "muscle.chest", "Triceps" to "muscle.triceps")
        assertThat(file.exercise().muscles).containsExactly("m3", "m1", "m2")
    }
}
