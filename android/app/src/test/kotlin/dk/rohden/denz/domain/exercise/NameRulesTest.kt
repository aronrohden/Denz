package dk.rohden.denz.domain.exercise

import assertk.assertThat
import assertk.assertions.isEqualTo
import org.junit.Test

class NameRulesTest {
    private val existing =
        listOf(
            ExistingName("Biceps", archived = false),
            ExistingName("Neck", archived = true),
        )

    private fun error(input: String) = (validateName(input, existing) as? NameResult.Invalid)?.error

    @Test
    fun aNameIsTrimmed() {
        assertThat(validateName("  Serratus  ", existing)).isEqualTo(NameResult.Valid("Serratus"))
    }

    @Test
    fun onlySpacesIsEmpty() {
        assertThat(error("")).isEqualTo(NameError.EMPTY)
        assertThat(error("    ")).isEqualTo(NameError.EMPTY)
    }

    @Test
    fun fortyCharactersFitAndFortyOneDoNot() {
        assertThat(validateName("a".repeat(40), existing)).isEqualTo(NameResult.Valid("a".repeat(40)))
        assertThat(error("a".repeat(41))).isEqualTo(NameError.TOO_LONG)
    }

    @Test
    fun anEmojiCountsAsOneCharacter() {
        val name = "\uD83D\uDCAA".repeat(40)

        assertThat(validateName(name, existing)).isEqualTo(NameResult.Valid(name))
        assertThat(error(name + "\uD83D\uDCAA")).isEqualTo(NameError.TOO_LONG)
    }

    @Test
    fun lineBreaksAndOtherControlCharactersAreInvalid() {
        listOf("a\nb", "a\rb", "a\tb", "a\u0000b", "a\u0085b", "a\u2028b", "a\u2029b", "Neck\n", "a\uD800").forEach {
            assertThat(error(it), name = it).isEqualTo(NameError.INVALID_CHARACTERS)
        }
    }

    @Test
    fun aNameIsUniqueIgnoringCaseAndOuterSpaces() {
        assertThat(error("biceps ")).isEqualTo(NameError.DUPLICATE)
        assertThat(error("BICEPS")).isEqualTo(NameError.DUPLICATE)
    }

    @Test
    fun aNameOfAnArchivedItemIsReportedAsSuch() {
        assertThat(error("neck")).isEqualTo(NameError.DUPLICATE_ARCHIVED)
    }

    @Test
    fun caseIsFoldedWithoutTheRulesOfTheRegion() {
        val others = listOf(ExistingName("iliacus", archived = false))

        assertThat(validateName("ILIACUS", others)).isEqualTo(NameResult.Invalid(NameError.DUPLICATE))
    }
}
