package dk.rohden.denz.domain.exercise

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import org.junit.Test

class NamingHintsTest {
    private val others =
        listOf(
            HintedExercise("Curl", "Curl", emptySet(), emptyList()),
            HintedExercise("Chest Press", "Chest Press", emptySet(), listOf("Bench Press")),
            HintedExercise("Seated Single-Arm Row", "Row", setOf("seated", "single"), emptyList()),
        )

    private fun hints(
        movement: String,
        variationIds: Set<String> = emptySet(),
    ) = namingHints(
        movement,
        variationIds,
        others,
        variations = listOf("Incline", "Close-Grip", "Close"),
        equipment = listOf("Dumbbell", "Smith Machine"),
    )

    @Test
    fun theSameMovementAndVariationsInAnyOrderIsNamed() {
        assertThat(hints("curl")).containsExactly(NamingHint.SameName)
        assertThat(hints("Row", setOf("single", "seated"))).containsExactly(NamingHint.SameName)
        assertThat(hints("Chest Press", setOf("decline"))).isEmpty()
    }

    @Test
    fun anAlternateNameOfAnExerciseWithTheSameVariationsIsNamed() {
        assertThat(hints("bench press")).containsExactly(NamingHint.KnownAs("Chest Press", "Bench Press"))
        assertThat(hints("Bench Press", setOf("decline"))).isEmpty()
    }

    @Test
    fun aMovementThatStartsWithAVariationOrEquipmentIsNamedByWholeWords() {
        assertThat(hints("Incline Dumbbell Chest Press")).containsExactly(NamingHint.StartsWithVariation("Incline"))
        assertThat(hints("dumbbell Fly")).containsExactly(NamingHint.StartsWithEquipment("Dumbbell"))
        assertThat(hints("close grip Bench")).containsExactly(NamingHint.StartsWithVariation("Close-Grip"))
        assertThat(hints("Smith Machine Squat")).containsExactly(NamingHint.StartsWithEquipment("Smith Machine"))
        assertThat(hints("Inclined Press")).isEmpty()
        assertThat(hints("Press Incline")).isEmpty()
        assertThat(hints("  ")).isEmpty()
    }
}
