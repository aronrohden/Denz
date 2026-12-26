package dk.rohden.denz.domain.exercise

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import org.junit.Test

private val LIVE = mapOf("chest" to "Chest", "triceps" to "Triceps", "delts" to "Front delts")

class DisplayMappingTest {
    @Test
    fun referencesKeepTheirOrder() {
        assertThat(resolveReferences(listOf("triceps", "chest", "delts"), LIVE))
            .containsExactly("Triceps", "Chest", "Front delts")
    }

    @Test
    fun missingAndRepeatedReferencesAreLeftOutAndGapsClosed() {
        assertThat(resolveReferences(listOf("gone", "chest", "chest"), LIVE)).containsExactly("Chest")
        assertThat(resolveReferences(listOf(null, "delts"), LIVE)).containsExactly("Front delts")
        assertThat(resolveReferences(listOf("gone", null), LIVE)).isEmpty()
    }

    @Test
    fun aNameOverTheLimitIsCutWithAnEllipsis() {
        assertThat("a".repeat(40).cutForDisplay(40)).isEqualTo("a".repeat(40))
        assertThat("a".repeat(41).cutForDisplay(40)).isEqualTo("a".repeat(40) + "…")
        assertThat("😀😀😀".cutForDisplay(2)).isEqualTo("😀😀…")
    }
}
