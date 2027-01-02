package dk.rohden.denz.home.ui

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import dk.rohden.denz.data.masterdata.Exercise
import dk.rohden.denz.data.masterdata.MuscleGroup
import dk.rohden.denz.domain.bodymap.BodyRegion
import dk.rohden.denz.domain.bodymap.Emphasis
import dk.rohden.denz.domain.program.PlanSet
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.testing.muscle
import dk.rohden.denz.testing.taggedBlock
import dk.rohden.denz.testing.taggedExercise
import org.junit.Test

class TargetMusclesTest {
    private val chest = muscle("chest", "Chest")
    private val triceps = muscle("triceps", "Triceps")
    private val frontDelts = muscle("front_delts", "Front delts")
    private val biceps = muscle("biceps", "Biceps")

    @Test
    fun primaryMusclesAreStrongTheOthersLightAndStrongOnesComeFirst() {
        val targets =
            targets(
                taggedExercise("press", chest, triceps, frontDelts),
                taggedExercise("overhead", frontDelts, triceps),
            )

        assertThat(targets.shown())
            .containsExactly(
                "Chest" to Emphasis.STRONG,
                "Front delts" to Emphasis.STRONG,
                "Triceps" to Emphasis.LIGHT,
            )
        val levels = CardTargets(targets).levels
        assertThat(levels[BodyRegion.CHEST]).isEqualTo(Emphasis.STRONG)
        assertThat(levels[BodyRegion.FRONT_DELTS]).isEqualTo(Emphasis.STRONG)
        assertThat(levels[BodyRegion.TRICEPS]).isEqualTo(Emphasis.LIGHT)
    }

    @Test
    fun theStrongestRoleWinsAndTheMuscleIsListedOnce() {
        val targets =
            targets(taggedExercise("press", chest, biceps, triceps), taggedExercise("extension", triceps))

        assertThat(targets.shown())
            .containsExactly(
                "Chest" to Emphasis.STRONG,
                "Triceps" to Emphasis.STRONG,
                "Biceps" to Emphasis.LIGHT,
            )
    }

    @Test
    fun onlyTheSessionsOwnMusclesAreShownSoARecentlyTrainedOneIsNeutral() {
        val levels = CardTargets(targets(taggedExercise("curl", biceps))).levels

        assertThat(levels[BodyRegion.CHEST]).isEqualTo(Emphasis.NONE)
        assertThat(BodyRegion.entries.filter { levels[it] != Emphasis.NONE }).containsExactly(BodyRegion.BICEPS)
    }

    @Test
    fun allMusclesAreKeptHoweverManyThereAre() {
        val muscles = (1..9).map { muscle(null, "Muscle $it") }

        val targets = targets(*muscles.map { taggedExercise(it.name, it) }.toTypedArray())

        assertThat(targets.map { it.name }).isEqualTo(muscles.map { it.name })
    }

    @Test
    fun exercisesWithoutTagsOrThatAreGoneTargetNothing() {
        assertThat(targets(taggedExercise("run"), taggedExercise("row"))).isEmpty()
        assertThat(TargetMuscles.of(listOf(taggedBlock("gone")), emptyMap())).isEmpty()
    }

    @Test
    fun aRenamedDefaultGroupKeepsItsRegionAndShowsItsNewName() {
        val targets = targets(taggedExercise("squat", muscle("quads", "Quadriceps")))

        assertThat(targets.single().name).isEqualTo("Quadriceps")
        assertThat(CardTargets(targets).levels[BodyRegion.QUADS]).isEqualTo(Emphasis.STRONG)
    }

    @Test
    fun aGroupTheUserMadeIsListedWithoutARegion() {
        val card = CardTargets(targets(taggedExercise("punch", muscle(null, "Serratus"))))

        assertThat(card.muscles.shown()).containsExactly("Serratus" to Emphasis.STRONG)
        assertThat(BodyRegion.entries.filter { card.levels[it] != Emphasis.NONE }).isEmpty()
    }

    @Test
    fun anArchivedGroupIsStillShown() {
        val archived = chest.copy(archived = true)

        assertThat(targets(taggedExercise("press", archived)).shown()).containsExactly("Chest" to Emphasis.STRONG)
    }

    @Test
    fun aBlockOfWarmUpSetsAloneCountsToo() {
        val warmUp = PlanSet("set", SetKind.Known.WARMUP, 10, 20.0, null, null, null, null)
        val block = taggedBlock("press").copy(sets = listOf(warmUp))

        val targets = TargetMuscles.of(listOf(block), mapOf("press" to taggedExercise("press", chest)))

        assertThat(targets.shown()).containsExactly("Chest" to Emphasis.STRONG)
    }

    @Test
    fun blocksOfTheSameExerciseCountOnce() {
        val press = taggedExercise("press", chest)

        val targets = TargetMuscles.of(listOf(taggedBlock("press"), taggedBlock("press")), mapOf("press" to press))

        assertThat(targets.shown()).containsExactly("Chest" to Emphasis.STRONG)
    }

    private fun targets(vararg exercises: Exercise) =
        TargetMuscles.of(exercises.map { taggedBlock(it.id) }, exercises.associateBy { it.id })

    private fun List<TargetMuscle>.shown() = map { it.name to it.emphasis }
}
