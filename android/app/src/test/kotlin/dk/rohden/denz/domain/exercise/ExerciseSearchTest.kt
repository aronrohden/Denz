package dk.rohden.denz.domain.exercise

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import org.junit.Test

class ExerciseSearchTest {
    private val chestPress =
        ExerciseSearch(listOf("Barbell", "Chest Press"), alternateNames = listOf("Bench Press"))
    private val inclineChestPress =
        ExerciseSearch(listOf("Incline", "Dumbbell", "Chest Press"), alternateNames = listOf("Bench Press"))

    private fun ExerciseSearch.find(query: String) = match(searchWords(query))

    @Test
    fun caseMakesNoDifference() {
        assertThat(chestPress.find("CHEST")).isNotNull()
        assertThat(inclineChestPress.find("CHEST")).isNotNull()
        assertThat(ExerciseSearch(listOf("Deadlift"), emptyList()).find("CHEST")).isNull()
    }

    @Test
    fun everyWordMustBeFoundInAnyOrder() {
        assertThat(inclineChestPress.find("dumb incline")).isNotNull()
        assertThat(chestPress.find("dumb incline")).isNull()
        assertThat(inclineChestPress.find("incline squat")).isNull()
    }

    @Test
    fun anAlternateNameIsNamedOnlyWhenItIsNeeded() {
        assertThat(inclineChestPress.find("incline bench")?.alternateNames.orEmpty()).containsExactly("Bench Press")
        assertThat(inclineChestPress.find("press")?.alternateNames.orEmpty()).isEmpty()
    }

    @Test
    fun hyphensAndApostrophesAreIgnored() {
        val pullUp = ExerciseSearch(listOf("Pull-Up"), emptyList())
        listOf("pullup", "pull up", "pull-up").forEach { assertThat(pullUp.find(it), name = it).isNotNull() }
        val carry = ExerciseSearch(listOf("Farmer's Carry"), emptyList())
        listOf("farmers", "farmer's", "farmer’s carry").forEach { assertThat(carry.find(it), name = it).isNotNull() }
    }

    @Test
    fun accentsAreIgnored() {
        val exercise = ExerciseSearch(listOf("Développé couché"), emptyList())

        assertThat(exercise.find("developpe")).isNotNull()
        assertThat(exercise.find("couché")).isNotNull()
    }

    @Test
    fun theSearchTextIsCutAtAHundredCharacters() {
        assertThat(capSearchText("a".repeat(101))).isEqualTo("a".repeat(100))
        assertThat(capSearchText("😀".repeat(101))).isEqualTo("😀".repeat(100))
        assertThat(searchWords("a".repeat(100) + " zzz")).containsExactly("a".repeat(100))
    }

    @Test
    fun anEmptySearchFindsEverything() {
        assertThat(chestPress.find("  - ")).isNotNull()
    }
}
