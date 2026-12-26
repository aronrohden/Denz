package dk.rohden.denz.domain.exercise

import assertk.assertThat
import assertk.assertions.doesNotContain
import assertk.assertions.isEqualTo
import dk.rohden.denz.domain.exercise.WeightConvention.Known
import org.junit.Test

private val WORDS =
    NameWords(
        weighted = "Weighted",
        assisted = "Assisted",
        conventions = Known.entries.associateWith { it.code } + mapOf(Known.PER_HAND to "pair"),
    )

class ExerciseNamesTest {
    private fun option(
        equipment: String,
        convention: WeightConvention = Known.TOTAL_INCL_BAR,
        showInName: Boolean = true,
        id: String = "$equipment ${convention.code}",
    ) = NamedOption(id, equipment, showInName, convention)

    private fun name(
        movement: String,
        variations: List<String> = emptyList(),
        option: NamedOption? = null,
        options: List<NamedOption> = listOfNotNull(option),
        trackingType: TrackingType = TrackingType.Known.REPS_WEIGHT,
    ) = ExerciseNames.name(variations, movement, trackingType, WORDS, option, options)

    @Test
    fun theFullNameIsVariationsEquipmentAndMovement() {
        val name = name("Chest Press", listOf("Incline"), option("Dumbbell", Known.PER_HAND))

        assertThat(name).isEqualTo(ExerciseName("Incline Dumbbell", "Chest Press", "Incline Dumbbell Chest Press"))
    }

    @Test
    fun withoutAChosenOptionTheNameHasNoEquipment() {
        val name =
            name(
                "Chest Press",
                listOf("Incline"),
                options = listOf(option("Barbell"), option("Dumbbell", Known.PER_HAND)),
            )

        assertThat(name).isEqualTo(ExerciseName("Incline", "Chest Press", "Incline Chest Press"))
    }

    @Test
    fun aPartThatIsNotSetLeavesNoGap() {
        assertThat(name("Chest Press", option = option("Barbell")).full).isEqualTo("Barbell Chest Press")
        assertThat(name("Chest Press").full).isEqualTo("Chest Press")
        assertThat(name("Chest Press").setup).isEqualTo("")
        assertThat(name(" Row ", listOf("", "Seated"), option(" ")).full).isEqualTo("Seated Row")
    }

    @Test
    fun twoVariationsKeepTheOrderTheyWerePickedIn() {
        val name = name("Row", listOf("Seated", "Single-Arm"), option("Cable", Known.STACK))

        assertThat(name.full).isEqualTo("Seated Single-Arm Cable Row")
    }

    @Test
    fun equipmentThatIsNotPartOfNamesIsLeftOutOfTheFullNameButShownAbove() {
        val name = name("Pull-Up", option = option("Bodyweight", Known.BODYWEIGHT, showInName = false))

        assertThat(name).isEqualTo(ExerciseName("Bodyweight", "Pull-Up", "Pull-Up"))
    }

    @Test
    fun equipmentThatRepeatsTheMovementIsLeftOut() {
        val rowing = option("Rowing Machine", Known.BODYWEIGHT, showInName = false)

        assertThat(name("Rowing", option = rowing, trackingType = TrackingType.Known.DISTANCE_DURATION).full)
            .isEqualTo("Rowing")
    }

    @Test
    fun weightedAndAssistedOptionsSaySoBeforeTheEquipment() {
        val weighted = option("Bodyweight", Known.WEIGHTED, showInName = false)
        val assisted = option("Machine", Known.ASSISTED)

        assertThat(name("Pull-Up", option = weighted, options = listOf(weighted, assisted)))
            .isEqualTo(ExerciseName("Weighted", "Pull-Up", "Weighted Pull-Up"))
        assertThat(name("Pull-Up", option = assisted, options = listOf(weighted, assisted)))
            .isEqualTo(ExerciseName("Assisted Machine", "Pull-Up", "Assisted Machine Pull-Up"))
    }

    @Test
    fun twoOptionsWithTheSameNameBothAddTheirConventionInBrackets() {
        val pair = option("Dumbbell", Known.PER_HAND)
        val single = option("Dumbbell", Known.SINGLE)
        val options = listOf(pair, single, option("Barbell"))

        assertThat(name("Row", option = pair, options = options))
            .isEqualTo(ExerciseName("Dumbbell", "Row (pair)", "Dumbbell Row (pair)"))
        assertThat(name("Row", option = single, options = options).full).isEqualTo("Dumbbell Row (single)")
        assertThat(name("Row", option = options[2], options = options).full).isEqualTo("Barbell Row")
    }

    @Test
    fun withoutWeightNoConventionIsNamed() {
        val weighted = option("Bodyweight", Known.WEIGHTED, showInName = false)
        val name = name("Crunch", option = weighted, trackingType = TrackingType.Known.REPS)

        assertThat(name.full).isEqualTo("Crunch")
        assertThat(name.setup).isEqualTo("Bodyweight")
        val pair = option("Dumbbell", Known.PER_HAND)
        val single = option("Dumbbell", Known.SINGLE)
        val hidden =
            name("Crunch", option = pair, options = listOf(pair, single), trackingType = TrackingType.Known.REPS)
        assertThat(hidden.full).doesNotContain("(")
    }

    @Test
    fun anUnknownConventionAddsNothing() {
        val unknown = option("Sled", WeightConvention.Unknown("tempo"))
        val plain = option("Sled")

        assertThat(name("Push", option = unknown, options = listOf(unknown, plain)).full).isEqualTo("Sled Push")
    }
}
